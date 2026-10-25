package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.ReportIntervals
import com.suenara.gitlabstats.util.ZoneClassifier
import kotlinx.serialization.json.*

/**
 * Action to generate a motivational leaderboard for code reviewers.
 *
 * JSON configuration:
 * {
 *   "name": "Monthly Leaderboard",
 *   "action": "generate_review_leaderboard",
 *   "project": "project-name" or 123,
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",     // optional, master window start (retro reports); omit for all time
 *   "to_date": "2024-03-31",       // optional, master window end
 *   "output": "leaderboard",       // output filename (without .html)
 *   "exclude_users": ["bot-username", "service-account"],  // optional, list of usernames to exclude
 *   "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],  // optional, best to worst
 *   "zone_multipliers": [2.0, 1.3, 0.6] // optional, zone cut points as multiples of the team median score
 * }
 *
 * The page contains interval tabs (week / month / quarter / half-year / report
 * half-year / all time, default "month") computed from the collected data; the former
 * "period" parameter is gone (the "week"/"month" tabs reproduce the former WEEK/MONTH
 * quanta). Retro mode: when from_date/to_date is declared (either one is enough, the
 * other boundary stays open - see ReportIntervals.windowsFor), the page shows a single
 * "custom" tab with the requested window, and the CSV summary and the registry
 * dateRange cover that retro window.
 *
 * Output:
 * - HTML report in reports/$output.html
 * - CSV summary in summary/$date $output.csv (default "month" interval, or the retro window)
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
        val result = getReviewLeaderboard(projectId, fromDate, toDate, excludeUsers, includeUsers)

        // Generate HTML
        val title = actionName ?: "Code Review Leaderboard"
        useCaseFactory.generateReviewLeaderboardHtml(output, result, title, zoneNames, zoneMultipliers)

        // Generate CSV summary from the default interval slice ("month" tab of the
        // page; a retro report's single CUSTOM slice is then the default, so the CSV
        // covers the whole requested range).
        val defaultSlice = ReportIntervals.defaultSlice(result.slices) { it.window }
        useCaseFactory.writeLeaderboardToFile(output, defaultSlice.entries, zoneNames, zoneMultipliers)

        // Registry dateRange = the default interval window (what the page opens with);
        // the full data range of the page stays visible inside the report header.
        val dateRange = DateRange(defaultSlice.window.start, defaultSlice.window.end)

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
