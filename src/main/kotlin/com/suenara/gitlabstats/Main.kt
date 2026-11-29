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
 * Watchdog for the silent CI hangs (td-066): dumps every thread's stack once the run has made
 * no progress for ten minutes. Progress is measured by completed actions, not by log lines: a
 * stalled CI log pipe hides a working run, and a chatty stall looks like progress. While an
 * HTTP exchange is in flight the idle time of the HTTP client counts too, since a hang inside a
 * single exchange leaves the action that owns it unfinished; with no exchange in flight, "no
 * request for ten minutes" is the normal state of the report phase, not a hang. The hang is
 * caught regardless of the layer it sits in - HTTP, ObjectBox, parsing, report generation, a
 * starved Dispatchers.IO or a wait for the RateLimiter permit.
 *
 * Each dump goes to `watchdog-dump.txt` in the working directory, up to three of them five
 * minutes apart, and is printed to stderr when the file cannot be written. The file is meant to
 * reflect the current process only: a file left by an earlier run is deleted when the delete
 * succeeds, a failure is reported on stderr. Each dump prints the top frames only, up to fifteen
 * per thread, closed by a `... N more frames` line when the stack is deeper.
 *
 * The first dump does not fail the process: a single action can legitimately run past the stall
 * threshold - a cold LLM request, a long ObjectBox pass, a lone `build_site` with no neighbours
 * to complete - and such a run must not be killed. The process is failed only once the stall has
 * outlasted the longest expected operation (forty-five minutes), and only after a dump is
 * confirmed on disk. Failing the job here, before the CI stuck-detector does, lets the artifact
 * collector publish the dump; a job killed by the stuck-detector uploads nothing.
 */
private fun startHangWatchdog(api: GitlabApi, controller: ActionController) {
    val stallMs = 10 * 60 * 1000L
    val repeatMs = 5 * 60 * 1000L
    val maxDumps = 3
    // Halt only after a stall longer than the longest expected single operation, so a healthy
    // long action is dumped but never killed, while a real stop still fails the job in time.
    val haltMs = 45 * 60 * 1000L
    val maxFrames = 15
    // The CI job can publish this file as a job artifact.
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
        // True once a dump of this run is confirmed on disk; halt is gated on it so the job is
        // never failed onto a missing file or onto a stale dump left by an earlier run. A failed
        // write does not clear it - the bytes already on disk survive - only resumed progress does.
        var dumpOnDisk = false
        // The stderr fallback (the whole dump printed because nothing reached the disk) fires at
        // most once per stall; repeated failures then report only the one-line message from the
        // write handler below.
        var fallbackPrinted = false
        while (true) {
            try {
                Thread.sleep(60_000L)
                val inFlight = api.inFlightCount()
                val logSilence = L.sinceLastLogMillis()
                // Completions, not log lines: a stalled log pipe looks like silence to CI
                // while the run keeps working, and a chatty stall looks like progress.
                val noProgress = controller.sinceLastCompletionMillis()
                // The HTTP counter only means "stuck" while an exchange is in flight: with
                // none in flight it grows monotonically, so a quiet report phase would read
                // as a hang.
                val httpIdle = api.sinceLastActivityMillis()
                val httpStall = if (inFlight > 0) httpIdle else 0L
                // Each measure resets on the matching event, so the maximum is the continuous
                // stretch without any progress - the run is stuck for that long.
                val stalledFor = maxOf(noProgress, httpStall)
                val now = System.currentTimeMillis()
                if (stalledFor <= stallMs) {
                    // Progress resumed: a later stall is a new incident with its own dumps.
                    dumpsMade = 0
                    lastDump = 0L
                    dumpOnDisk = false
                    fallbackPrinted = false
                    continue
                }
                if (dumpsMade < maxDumps && now - lastDump > repeatMs) {
                    lastDump = now
                    val number = dumpsMade + 1
                    val header =
                        "WATCHDOG: dump #$number at ${LocalDateTime.now()} - no completed action " +
                            "for ${stalledFor / 1000}s (log-silence=${logSilence / 1000}s, " +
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
                    // Written in a single call so a reader never sees a partial dump.
                    val written = runCatching {
                        if (number == 1) dumpFile.writeText(dump) else dumpFile.appendText("\n$dump")
                    }.onFailure {
                        System.err.println("WATCHDOG: cannot write watchdog-dump.txt: $it")
                    }.isSuccess
                    if (written) {
                        dumpsMade++
                        dumpOnDisk = true
                    } else if (!dumpOnDisk && !fallbackPrinted) {
                        // A dump written earlier in this stall stays a valid artifact, so a failed
                        // write does not clear `dumpOnDisk`. With nothing on disk the log is the
                        // only remaining sink: the whole dump goes to stderr once per stall, since
                        // repeating it on every failure would flood the log. It runs on its own
                        // daemon thread so a print blocked on a clogged pipe cannot freeze this
                        // loop. The write is retried after `repeatMs` (five minutes), not on the
                        // next one-minute tick, because `lastDump` moves before the attempt.
                        fallbackPrinted = true
                        Thread({
                            System.err.println(dump)
                        }, "watchdog-fallback").apply {
                            isDaemon = true
                            start()
                        }
                    }
                }
                // Fail the job from here instead of being killed by the stuck-detector: a job
                // killed that way uploads no artifacts, so the dump would never reach anyone.
                if (stalledFor > haltMs) {
                    if (dumpOnDisk) {
                        System.err.println(
                            "WATCHDOG: no progress for ${stalledFor / 1000}s, halting to publish the dump"
                        )
                        Runtime.getRuntime().halt(42)
                    } else {
                        System.err.println(
                            "WATCHDOG: no progress for ${stalledFor / 1000}s, " +
                                "but no dump is on disk; not halting"
                        )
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
