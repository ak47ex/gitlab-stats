package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.util.concurrentMap
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ActionController(
    private val reportRegistry: ReportRegistry? = null
) {
    private val actions = hashMapOf<String, Action>()

    // Progress by completed actions, not by log lines (td-066): a stalled CI log pipe
    // hides a working run, and a quiet one hides a stuck run - only completions are
    // an honest progress signal. Read by the hang watchdog.
    private val completedActions = java.util.concurrent.atomic.AtomicLong()
    private val lastCompletionAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())

    /**
     * Число завершённых действий; упавшее действие тоже считается завершённым. Читает
     * watchdog зависаний для заголовка дампа.
     */
    fun completedCount(): Long = completedActions.get()

    /**
     * Время с последнего завершённого действия (успешного или упавшего). До первого
     * завершения отсчёт идёт от конструирования контроллера. Действия, отменённые при
     * остановке прогона, тоже сдвигают метку.
     */
    fun sinceLastCompletionMillis(): Long = System.currentTimeMillis() - lastCompletionAt.get()
    fun register(action: Action) {
        check(!actions.containsKey(action.name)) { "Action \"${action.name}\" already registered!" }
        actions[action.name] = action

        // Set report registry for report-generating actions
        if (action is ReportGeneratingAction && reportRegistry != null) {
            action.setReportRegistry(reportRegistry)
        }
    }

    /**
     * Runs every declared action concurrently, isolating failures so one bad entry cannot
     * take the batch down.
     *
     * @return the number of actions that failed. Callers should surface a non-zero result
     *   to the exit code: with failures isolated, a partial run otherwise looks exactly
     *   like a complete one from the outside.
     */
    suspend fun run(declaration: JsonArray): Int {
        val failures = java.util.concurrent.ConcurrentLinkedQueue<String>()
        declaration.jsonArray.asFlow()
            .concurrentMap { element ->
                // Actions run concurrently through flatMapMerge, where one thrown exception
                // cancels every sibling. A single bad date or a full cache database used to
                // cost the whole batch: 22 of 27 reports were lost that way while each of
                // them could have completed. The whole body is guarded, parsing included -
                // a config entry without an "action" field would otherwise take the batch
                // down before the guard is even reached.
                try {
                    val name = element.jsonObject.getValue("action").jsonPrimitive.content
                    val action = actions[name]
                    if (action != null) {
                        // Ensure registry is set for report-generating actions
                        if (action is ReportGeneratingAction && reportRegistry != null) {
                            action.setReportRegistry(reportRegistry)
                        }
                        action.run(element.jsonObject)
                    } else {
                        L.warn("Unsupported action \"$name\"")
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Cooperative cancellation must keep propagating, otherwise structured
                    // concurrency breaks.
                    throw e
                } catch (e: Throwable) {
                    val label = actionLabel(element)
                    failures += label
                    L.error("Action \"$label\" failed: ${e.message}", e)
                } finally {
                    completedActions.incrementAndGet()
                    lastCompletionAt.set(System.currentTimeMillis())
                }
            }
            .collect()

        if (failures.isNotEmpty()) {
            L.warn("Failed actions (${failures.size}): ${failures.joinToString(", ")}")
        }
        return failures.size
    }

    /**
     * Best-effort label for logging. Must not throw: it runs while handling another
     * failure, and a malformed "name" would otherwise mask the original error.
     */
    private fun actionLabel(element: kotlinx.serialization.json.JsonElement): String {
        return runCatching {
            val obj = element.jsonObject
            (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: (obj["action"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        }.getOrNull() ?: "<unparsable declaration>"
    }
}