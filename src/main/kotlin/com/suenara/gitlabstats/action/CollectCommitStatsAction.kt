package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Action to collect commit statistics with additions/deletions.
 *
 * JSON configuration:
 * {
 *   "name": "Commit Stats",
 *   "action": "collect_commit_stats",
 *   "project": "project-name" or 123,
 *   "from_date": "2024-03-01",     // optional, ISO format
 *   "to_date": "2024-03-31",       // optional, ISO format
 *   "author_email": "user@email.com", // optional, filter by author email
 *   "output": "filename-prefix"    // optional, if empty - output to logs
 * }
 */
class CollectCommitStatsAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "collect_commit_stats"

    override suspend fun run(declaration: JsonObject) = CollectCommitStatsAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: this.name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val authorEmail = declaration["author_email"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content

        val stats = when (val projectValue = project as JsonPrimitive) {
            is JsonPrimitive -> {
                if (projectValue.isString) {
                    useCaseFactory.getCommitStats(projectValue.content, fromDate, toDate, authorEmail)
                } else {
                    useCaseFactory.getCommitStats(projectValue.long, fromDate, toDate, authorEmail)
                }
            }
            else -> throw IllegalArgumentException("Invalid project value")
        }

        output?.let {
            useCaseFactory.writeCommitStatsToFile(it, stats)
        } ?: run {
            stats.forEachIndexed { index, (authorName, authorEmail, commits, additions, deletions, total) ->
                L.info("${index + 1},$authorName,$authorEmail,$commits,$additions,$deletions,$total")
            }
        }

        L.info("${actionName ?: this.name} done!")
    }
}
