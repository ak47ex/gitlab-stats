package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
import com.suenara.gitlabstats.usecase.UserFilter
import com.suenara.gitlabstats.usecase.WhitelistUserFilter
import com.suenara.gitlabstats.util.ZoneClassifier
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
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",     // optional, ISO format
 *   "to_date": "2024-03-31",       // optional, ISO format
 *   "output": "report-filename",   // output filename (without .html)
 *   "exclude_users": ["bot-username", "service-account"],  // optional, list of usernames to exclude
 *   "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],  // optional, best to worst
 *   "zone_multipliers": [2.0, 1.3, 0.6] // optional, zone cut points as multiples of the team median score
 * }
 */
class GenerateUserStatsReportAction(private val useCaseFactory: UseCaseFactory) : ReportGeneratingAction {
    override val name: String = "generate_user_stats_report"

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
        val output = declaration["output"]?.jsonPrimitive?.content ?: "user-stats-report"
        val projectName = declaration["project_name"]?.jsonPrimitive?.content

        // Parse exclude_users list
        val excludeUsers = (declaration["exclude_users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Parse users whitelist
        val includeUsers = (declaration["users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet()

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
        useCaseFactory.generateUserStatsHtml(output, stats, title, dateRange, zoneNames, zoneMultipliers)

        // Also generate CSV summary
        useCaseFactory.writeFullStatsToFile(output, stats, zoneNames = zoneNames, zoneMultipliers = zoneMultipliers)

        // Register report in registry
        val reportDateRange = dateRange?.let { DateRange(it.first, it.second) }
        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = reportDateRange,
            category = ReportCategory.USER_STATS,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: this.name} done! Generated: reports/$output.html")
    }
}
