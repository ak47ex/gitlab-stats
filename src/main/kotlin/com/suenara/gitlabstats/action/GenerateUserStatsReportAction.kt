package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
import com.suenara.gitlabstats.usecase.UserFilter
import com.suenara.gitlabstats.usecase.WhitelistUserFilter
import kotlinx.serialization.json.*
import java.time.LocalDate

/**
 * Action to generate comprehensive user statistics report as HTML.
 *
 * JSON configuration:
 * {
 *   "name": "Monthly Report",
 *   "action": "generate_user_stats_report",
 *   "project": "project-name" or 123,
 *   "from_date": "2024-03-01",     // optional, ISO format
 *   "to_date": "2024-03-31",       // optional, ISO format
 *   "output": "report-filename",   // output filename (without .html)
 *   "exclude_users": ["bot-username", "service-account"]  // optional, list of usernames to exclude
 * }
 */
class GenerateUserStatsReportAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "generate_user_stats_report"

    override suspend fun run(declaration: JsonObject) = GenerateUserStatsReportAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: this.name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "user-stats-report"

        // Parse exclude_users list
        val excludeUsers = (declaration["exclude_users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Parse users whitelist
        val includeUsers = (declaration["users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet()

        val projectId = when (val projectValue = project) {
            is JsonPrimitive -> {
                if (projectValue.isString) {
                    useCaseFactory.findProject(projectValue.content).first().id
                } else {
                    projectValue.long
                }
            }
            else -> throw IllegalArgumentException("Invalid project value")
        }

        // Create user filter
        val userFilter = when {
            includeUsers != null && includeUsers.isNotEmpty() -> {
                val filters = mutableListOf<UserFilter>(WhitelistUserFilter(includeUsers))
                filters.add(BotUserFilter())
                if (excludeUsers.isNotEmpty()) {
                    filters.add(BotUserFilter(excludeUsers))
                }
                CompositeUserFilter(filters)
            }
            excludeUsers.isNotEmpty() -> {
                CompositeUserFilter(listOf(
                    BotUserFilter(),
                    BotUserFilter(excludeUsers)
                ))
            }
            else -> BotUserFilter()
        }

        // Collect full stats with user filter
        val getFullUserStats = useCaseFactory.getFullUserStats(userFilter)
        val stats = getFullUserStats(projectId, fromDate, toDate)

        // Parse date range
        val dateRange = if (fromDate != null && toDate != null) {
            LocalDate.parse(fromDate) to LocalDate.parse(toDate)
        } else null

        // Generate HTML
        val title = actionName ?: "GitLab User Statistics"
        useCaseFactory.generateUserStatsHtml(output, stats, title, dateRange)

        // Also generate CSV summary
        useCaseFactory.writeFullStatsToFile(output, stats)

        L.info("${actionName ?: this.name} done! Generated: reports/$output.html")
    }
}
