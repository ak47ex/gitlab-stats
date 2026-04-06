package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.WhitelistUserFilter
import kotlinx.serialization.json.*

/**
 * Action to aggregate statistics across multiple projects.
 *
 * JSON configuration:
 * {
 *   "name": "Cross-Team Q1 Stats",
 *   "action": "aggregate_cross_team_stats",
 *   "projects": [
 *     {"id": 32534, "name": "Android App"},
 *     {"id": 12345, "name": "Backend Services"}
 *   ],
 *   "from_date": "2025-01-01",
 *   "to_date": "2025-03-31",
 *   "output": "cross-team-q1",
 *   "exclude_users": ["bot-username"]
 * }
 *
 * Output:
 * - HTML report in reports/$output.html
 * - Aggregated leaderboard combining all projects
 * - Team comparison table side-by-side
 */
class AggregateCrossTeamStatsAction(
    private val useCaseFactory: UseCaseFactory
) : ReportGeneratingAction {
    override val name: String = "aggregate_cross_team_stats"

    private var reportRegistry: ReportRegistry? = null

    override fun setReportRegistry(registry: ReportRegistry) {
        this.reportRegistry = registry
    }

    override suspend fun run(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: name}")

        // Parse projects list
        val projectsArray = (declaration["projects"] as? JsonArray)
            ?: throw IllegalArgumentException("\"projects\" array is required for cross-team aggregation")

        val projects = projectsArray.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj["id"]?.jsonPrimitive?.long
            val name = obj["name"]?.jsonPrimitive?.content
            if (id != null && name != null) {
                id to name
            } else null
        }

        if (projects.isEmpty()) {
            throw IllegalArgumentException("At least one project is required for cross-team aggregation")
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "cross-team-stats"

        // Parse exclude_users list
        val excludeUsers = (declaration["exclude_users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Parse include_users list (whitelist)
        val includeUsers = (declaration["users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet()

        L.info("Aggregating stats from ${projects.size} projects: ${projects.map { it.second }.joinToString(", ")}")

        // Collect and aggregate stats
        val result = useCaseFactory.aggregateCrossTeamStats(
            projects = projects,
            fromDate = fromDate,
            toDate = toDate,
            excludeUsers = excludeUsers,
            includeUsers = includeUsers
        )

        // Generate HTML
        val title = actionName ?: "Cross-Team Statistics"
        useCaseFactory.generateCrossTeamHtml(output, result, title)

        // Register report in registry
        val dateRange = if (fromDate != null && toDate != null) {
            DateRange(java.time.LocalDate.parse(fromDate), java.time.LocalDate.parse(toDate))
        } else {
            DateRange(result.periodStart, result.periodEnd)
        }

        val projectIds = projects.map { it.first }
        val projectNames = projects.toMap()

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = projectIds,
            projectNames = projectNames,
            dateRange = dateRange,
            category = ReportCategory.CROSS_TEAM,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: name} done! Generated: reports/$output.html")
    }
}
