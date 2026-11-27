package com.suenara.gitlabstats

import com.suenara.gitlabstats.action.*
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.storage.Box
import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.coroutines.async
import kotlinx.serialization.json.*
import java.io.File

suspend fun main(args: Array<String>) {
    L.info("\nApplication launched!")

    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }

    val api = GitlabApi(url, privateToken)
    startHangWatchdog(api)
    val repoFactory = RepositoryFactory(api)
    val useCaseFactory = UseCaseFactory(repoFactory)

    // Create report registry
    val reportRegistry = ReportRegistry()

    val actionController = ActionController(reportRegistry).apply {
        register(PrintReviewersAction(useCaseFactory))
//        register(PrintReviewersRetrospectivelyAction(useCaseFactory))
//        register(CollectSummaryAction())
//        register(CollectOpenMrsAction(useCaseFactory))
        // New actions for extended statistics
        register(CollectCommentsAction(useCaseFactory))
        register(CollectMrStatsAction(useCaseFactory))
        register(CollectUserEventsAction(useCaseFactory))
        register(CollectCommitStatsAction(useCaseFactory))
        register(GenerateUserStatsReportAction(useCaseFactory))
        register(GenerateReviewLeaderboardAction(useCaseFactory))
        // LLM-powered reports
        register(GenerateLLMReportAction(useCaseFactory))
        // Gamification reports
        register(GenerateGamificationReportAction(useCaseFactory))
        // Cross-team aggregation
        register(AggregateCrossTeamStatsAction(useCaseFactory))
        // Site builder
        register(BuildSiteAction(useCaseFactory))
    }

    val json = File(arguments[ArgumentsParser.Argument.ACTIONS]!!).inputStream().let {
        JsonFactory().decodeFromStream<JsonElement>(it)
    }

    // Separate build_site action from others - it must run last
    val allActions = json.jsonArray
    val buildSiteActions = JsonArray(allActions.filter {
        it.jsonObject["action"]?.jsonPrimitive?.content == "build_site"
    })
    val otherActions = JsonArray(allActions.filter {
        it.jsonObject["action"]?.jsonPrimitive?.content != "build_site"
    })

    // Run all actions except build_site in parallel
    var failedActions = 0
    try {
        if (otherActions.isNotEmpty()) {
            L.info("Running ${otherActions.size} report actions...")
            failedActions += runBatch(actionController, otherActions)
        }

        // Save report registry before building site
        reportRegistry.saveToFile(File("reports/.registry.json"))

        // Run build_site actions sequentially after all reports are done
        if (buildSiteActions.isNotEmpty()) {
            L.info("Running site builder...")
            failedActions += runBatch(actionController, buildSiteActions)
        }
    } finally {
        L.info("HTTP requests made: ${api.requestCount()}")
        // Release native ObjectBox resources deterministically instead of leaving them
        // to the JVM finalizer, which closes them from a foreign thread.
        Box.closeIfOpened()
    }

    if (failedActions > 0) {
        // Failures are isolated so the rest of the batch still produces output, which
        // means a partial run is indistinguishable from a complete one unless the exit
        // code says otherwise. Scripts and CI rely on this.
        L.warn("Application finished with $failedActions failed action(s)")
        kotlin.system.exitProcess(1)
    }

    L.info("Application finished!")
}

/**
 * Runs a batch and reports how many actions failed. Individual failures are already
 * isolated inside [ActionController]; anything surfacing here broke the batch as a whole,
 * before per-action counting could happen.
 *
 * In that case the exact number is unknown - some actions may already have written their
 * reports - so this returns 1 to mark the run as failed without claiming a count it cannot
 * verify. The only consumer is the `failedActions > 0` check driving the exit code.
 */
private suspend fun runBatch(controller: ActionController, batch: JsonArray): Int {
    return try {
        Environment.IO_SCOPE.async { controller.run(batch) }.await()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        L.error("Batch of ${batch.size} action(s) failed as a whole: ${e.message}", e)
        1
    }
}

/**
 * Watchdog for the silent CI hangs (td-066): when requests are in flight and none of them
 * has started or completed for ten minutes, dump every thread's stack to the log - the top
 * frames only, up to fifteen per thread, closed by a `... N more frames` line when the stack
 * is deeper, so the depth in the log is truncated. The dump shows what the run was doing
 * while an HTTP exchange was stuck. A hang outside the HTTP path - ObjectBox, parsing,
 * report generation, a starved Dispatchers.IO or a wait for the RateLimiter permit - leaves
 * no exchanges in flight, so it produces no dump.
 */
private fun startHangWatchdog(api: GitlabApi) {
    val stallMs = 10 * 60 * 1000L
    val repeatMs = 5 * 60 * 1000L
    val maxDumps = 3
    val maxFrames = 15
    Thread({
        var lastDump = 0L
        var dumpsMade = 0
        while (true) {
            try {
                Thread.sleep(60_000L)
                val inFlight = api.inFlightCount()
                // Silence, not just idle HTTP: the hang may sit in ObjectBox or report
                // code, where no request is in flight and the HTTP counter says nothing.
                val idle = maxOf(api.sinceLastActivityMillis(), L.sinceLastLogMillis())
                val now = System.currentTimeMillis()
                if (idle > stallMs && now - lastDump > repeatMs) {
                    if (dumpsMade >= maxDumps) {
                        // Each dump is hundreds of lines; repeating it for the whole stuck
                        // window (up to the stuck-killer, ~100 min) gets the CI log trimmed
                        // and loses the first dump, the one taken when the hang began.
                        L.warn("WATCHDOG: further dumps suppressed")
                        return@Thread
                    }
                    dumpsMade++
                    lastDump = now
                    L.warn("WATCHDOG: no HTTP activity for ${idle / 1000}s, in-flight=$inFlight - thread dump follows")
                    Thread.getAllStackTraces().forEach { (thread, stack) ->
                        val dump = buildString {
                            append("WATCHDOG thread '${thread.name}' state=${thread.state}")
                            stack.take(maxFrames).forEach { append("\n    at $it") }
                            if (stack.size > maxFrames) {
                                append("\n    ... ${stack.size - maxFrames} more frames")
                            }
                        }
                        L.warn(dump)
                    }
                }
            } catch (e: InterruptedException) {
                return@Thread
            } catch (e: Throwable) {
                // The watchdog must never take the run down, but silence here reads as
                // "no hang happened" - the opposite of the tool's purpose. Report on the raw
                // stderr instead of L: the log call may be the thing that just failed.
                System.err.println("WATCHDOG: dump failed: $e")
            }
        }
    }, "hang-watchdog").apply {
        isDaemon = true
        start()
    }
}
