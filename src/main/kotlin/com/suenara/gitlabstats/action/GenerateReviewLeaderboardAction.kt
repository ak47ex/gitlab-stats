package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.util.ZoneClassifier
import kotlinx.serialization.json.*
import java.time.LocalDate

/**
 * Action to generate a motivational leaderboard for code reviewers.
 *
 * JSON configuration:
 * {
 *   "name": "Monthly Leaderboard",
 *   "action": "generate_review_leaderboard",
 *   "project": "project-name" or 123,
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",     // optional, ISO format
 *   "to_date": "2024-03-31",       // optional, ISO format
 *   "period": "week",              // optional, day|week|two-weeks|month (default: week)
 *   "output": "leaderboard",       // output filename (without .html)
 *   "exclude_users": ["bot-username", "service-account"],  // optional, list of usernames to exclude
 *   "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],  // optional, best to worst
 *   "zone_multipliers": [2.0, 1.3, 0.6] // optional, zone cut points as multiples of the team median score
 * }
 *
 * Output:
 * - HTML report in reports/$output.html
 * - CSV summary in summary/$date $output.csv
 */
class GenerateReviewLeaderboardAction(private val useCaseFactory: UseCaseFactory) : ReportGeneratingAction {
    override val name: String = "generate_review_leaderboard"

    private var reportRegistry: ReportRegistry? = null

    override fun setReportRegistry(registry: ReportRegistry) {
        this.reportRegistry = registry
    }

    override suspend fun run(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: this.name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val period = declaration["period"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "review-leaderboard"
        val projectName = declaration["project_name"]?.jsonPrimitive?.content

        // Parse exclude_users list
        val excludeUsers = (declaration["exclude_users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Parse users whitelist
        val includeUsers = (declaration["users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Parse zone classification config
        val zoneNames = (declaration["zone_names"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.takeIf { it.isNotEmpty() } ?: ZoneClassifier.DEFAULT_ZONE_NAMES
        val zoneMultipliers = (declaration["zone_multipliers"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
            ?.takeIf { it.isNotEmpty() } ?: ZoneClassifier.DEFAULT_MEDIAN_MULTIPLIERS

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

        // Collect leaderboard stats
        val getReviewLeaderboard = useCaseFactory.getReviewLeaderboard
        val result = getReviewLeaderboard(projectId, fromDate, toDate, period, excludeUsers, includeUsers)

        // Generate HTML
        val title = actionName ?: "Code Review Leaderboard"
        useCaseFactory.generateReviewLeaderboardHtml(output, result, title, zoneNames, zoneMultipliers)

        // Generate CSV summary
        useCaseFactory.writeLeaderboardToFile(output, result, zoneNames, zoneMultipliers)

        // Register report in registry
        val dateRange = if (fromDate != null && toDate != null) {
            DateRange(LocalDate.parse(fromDate), LocalDate.parse(toDate))
        } else {
            DateRange(result.periodStart, result.periodEnd)
        }

        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = dateRange,
            category = ReportCategory.LEADERBOARD,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: this.name} done! Generated: reports/$output.html")
    }
}
