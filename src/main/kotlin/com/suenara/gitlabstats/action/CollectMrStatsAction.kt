package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import kotlinx.serialization.json.*

/**
 * Action to collect merge request statistics by author.
 *
 * JSON configuration:
 * {
 *   "name": "MR Authors Q1",
 *   "action": "collect_mr_stats",
 *   "project": "project-name" or 123,
 *   "from_date": "2024-01-01",  // optional, ISO format
 *   "to_date": "2024-03-31",    // optional, ISO format
 *   "users": ["username"] or [123],  // optional, filter by users
 *   "output": "filename-prefix"      // optional, if empty - output to logs
 * }
 */
class CollectMrStatsAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "collect_mr_stats"

    override suspend fun run(declaration: JsonObject) = CollectMrStatsAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: this.name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content

        val userIds = declaration["users"]?.jsonArray?.map {
            if (it.jsonPrimitive.isString) {
                useCaseFactory.getUser(it.jsonPrimitive.content).id
            } else {
                it.jsonPrimitive.long
            }
        }

        val stats = when (val projectValue = project as JsonPrimitive) {
            is JsonPrimitive -> {
                if (projectValue.isString) {
                    useCaseFactory.getMrStatsByAuthor(projectValue.content, fromDate, toDate, userIds)
                } else {
                    useCaseFactory.getMrStatsByAuthor(projectValue.long, fromDate, toDate, userIds)
                }
            }
            else -> throw IllegalArgumentException("Invalid project value")
        }

        output?.let {
            useCaseFactory.writeMrStatsToFile(it, stats)
        } ?: run {
            stats.forEachIndexed { index, (user, opened, merged, closed, total) ->
                L.info("${index + 1},${user.username},${user.name},$opened,$merged,$closed,$total")
            }
        }

        L.info("${actionName ?: this.name} done!")
    }
}
