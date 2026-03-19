package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Action to collect user events.
 *
 * JSON configuration:
 * {
 *   "name": "User Activity",
 *   "action": "collect_user_events",
 *   "user": "username" or 123,     // required
 *   "from_date": "2024-03-01",     // optional, ISO format
 *   "to_date": "2024-03-31",       // optional, ISO format
 *   "action_type": "commented",    // optional, filter by action type
 *   "target_type": "MergeRequest", // optional, filter by target type
 *   "output": "filename-prefix"    // optional, if empty - output to logs
 * }
 */
class CollectUserEventsAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "collect_user_events"

    override suspend fun run(declaration: JsonObject) = CollectUserEventsAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: this.name}")

        val user = requireNotNull(declaration["user"]) {
            "\"user\" is required for action. It could be id: Int or username: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val actionType = declaration["action_type"]?.jsonPrimitive?.content
        val targetType = declaration["target_type"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content

        val (userInfo, events) = when (val userValue = user as kotlinx.serialization.json.JsonElement) {
            is kotlinx.serialization.json.JsonPrimitive -> {
                if (userValue.isString) {
                    useCaseFactory.getUserEvents(userValue.content, actionType, targetType, fromDate, toDate)
                } else {
                    useCaseFactory.getUserEvents(userValue.long, actionType, targetType, fromDate, toDate)
                }
            }
            else -> throw IllegalArgumentException("Invalid user value")
        }

        output?.let {
            useCaseFactory.writeUserEventsToFile(it, userInfo, events)
        } ?: run {
            L.info("User: ${userInfo.username} (${userInfo.name})")
            L.info("Total events: ${events.size}")
            events.forEach { event ->
                L.info("${event.createdAt},${event.actionName},${event.targetType ?: ""},${event.targetTitle ?: ""}")
            }
        }

        L.info("${actionName ?: this.name} done!")
    }
}
