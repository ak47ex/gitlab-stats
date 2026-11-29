package com.suenara.gitlabstats

import com.suenara.gitlabstats.action.*
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.storage.Box
import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.coroutines.async
import kotlinx.serialization.json.*
import java.io.File
import java.time.LocalDateTime

suspend fun main(args: Array<String>) {
    L.info("\nApplication launched!")

    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }

    val api = GitlabApi(url, privateToken)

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

    startHangWatchdog(api, actionController)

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
 * Watchdog for the silent CI hangs (td-066): dumps every thread's stack when the logger has
 * printed nothing for ten minutes, or when an HTTP exchange is in flight and none has started
 * or completed for ten minutes. The hang is caught regardless of the layer it sits in - HTTP,
 * ObjectBox, parsing, report generation, a starved Dispatchers.IO or a wait for the RateLimiter
 * permit. The HTTP counter is consulted only while exchanges are in flight: with none in
 * flight, "no request for ten minutes" is the normal state of the report phase, not a hang.
 *
 * Each dump goes to two sinks: the log and `watchdog-dump.txt` in the working directory. The
 * file is written as a whole before the log, so the dump survives the case the log itself is
 * what hangs. The file is meant to reflect the current process only: a file left by an earlier
 * run is deleted when the delete succeeds, a failure is reported on stderr, and the stale file
 * may otherwise be published as this run's artifact. After that the file is appended to, one
 * block per dump. Each dump prints the top frames only, up to fifteen per thread, closed by a
 * `... N more frames` line when the stack is deeper, so the depth is truncated in both the log
 * and the file.
 *
 * Past the first dump the file is best-effort: if a log write blocks - a full CI pipe holds the
 * `System.out` monitor - the watchdog stalls in `L.warn` right after writing the file, so dumps
 * 2 and 3 never happen and the watchdog stops watching the process altogether.
 */
private fun startHangWatchdog(api: GitlabApi, controller: ActionController) {
    val stallMs = 10 * 60 * 1000L
    val repeatMs = 5 * 60 * 1000L
    val maxDumps = 3
    val maxFrames = 15
    // Written before the log for the reason above; the CI job can publish it as a job artifact.
    val dumpFile = File("watchdog-dump.txt")
    // A dump left by an earlier run in the same working directory would otherwise be published
    // as this run's artifact, and a run without a hang would ship someone else's stacks.
    val removed = runCatching { dumpFile.delete() }.getOrElse {
        System.err.println("WATCHDOG: cannot delete watchdog-dump.txt: $it")
        false
    }
    if (!removed && dumpFile.exists()) {
        System.err.println(
            "WATCHDOG: stale watchdog-dump.txt could not be removed; " +
                "it may be published as this run's artifact"
        )
    }
    Thread({
        var lastDump = 0L
        var dumpsMade = 0
        while (true) {
            try {
                Thread.sleep(60_000L)
                val inFlight = api.inFlightCount()
                val silence = L.sinceLastLogMillis()
                // Completions, not log lines: a stalled log pipe looks like silence to CI
                // while the run keeps working, and a chatty stall looks like progress.
                val noProgress = controller.sinceLastCompletionMillis()
                // The HTTP counter only means "stuck" while an exchange is in flight: with
                // none in flight it grows monotonically, so a quiet report phase would read
                // as a hang.
                val httpIdle = api.sinceLastActivityMillis()
                val httpStall = if (inFlight > 0) httpIdle else 0L
                val silentFor = maxOf(noProgress, httpStall)
                val now = System.currentTimeMillis()
                if (silentFor > stallMs && now - lastDump > repeatMs) {
                    if (dumpsMade >= maxDumps) {
                        // Each dump is hundreds of lines; repeating it for the whole stuck
                        // window (up to the stuck-killer, ~100 min) gets the CI log trimmed
                        // and loses the first dump, the one taken when the hang began.
                        L.warn("WATCHDOG: further dumps suppressed")
                        return@Thread
                    }
                    dumpsMade++
                    lastDump = now
                    val header =
                        "WATCHDOG: dump #$dumpsMade at ${LocalDateTime.now()} - silent for " +
                            "${silentFor / 1000}s (log-silence=${silence / 1000}s, " +
                                "actions-done=${controller.completedCount()}, " +
                            "http-idle=${httpIdle / 1000}s, in-flight=$inFlight) - thread dump follows"
                    val threadDumps = Thread.getAllStackTraces().map { (thread, stack) ->
                        buildString {
                            append("WATCHDOG thread '${thread.name}' state=${thread.state}")
                            stack.take(maxFrames).forEach { append("\n    at $it") }
                            if (stack.size > maxFrames) {
                                append("\n    ... ${stack.size - maxFrames} more frames")
                            }
                        }
                    }
                    val dump = buildString {
                        append(header)
                        threadDumps.forEach { append("\n\n").append(it) }
                        append("\n")
                    }
                    // Written in one call, before anything goes to the log: a blocked log write
                    // (a full CI pipe holds the System.out monitor) would otherwise stop the
                    // watchdog before the file is written and leave a partial dump on disk.
                    runCatching {
                        if (dumpsMade == 1) dumpFile.writeText(dump) else dumpFile.appendText("\n$dump")
                    }.onFailure {
                        System.err.println("WATCHDOG: cannot write watchdog-dump.txt: $it")
                    }
                    // Halt instead of returning: a job killed by the stuck-detector uploads
                    // no artifacts, so this dump would never reach anyone. Failing the job
                    // here lets the artifact collector pick watchdog-dump.txt up.
                    System.err.println("WATCHDOG: dump written, halting to publish it")
                    Runtime.getRuntime().halt(42)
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
