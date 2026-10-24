package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
import com.suenara.gitlabstats.usecase.ReportIntervals
import com.suenara.gitlabstats.usecase.UserFilter
import com.suenara.gitlabstats.usecase.WhitelistUserFilter
import com.suenara.gitlabstats.util.ZoneClassifier
import kotlinx.serialization.json.*

/**
 * Action to generate comprehensive user statistics report as HTML.
 *
 * JSON configuration:
 * {
 *   "name": "Monthly Report",
 *   "action": "generate_user_stats_report",
 *   "project": "project-name" or 123,
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",     // optional, ISO format (retro window start; see below)
 *   "to_date": "2024-03-31",       // optional, ISO format (retro window end; see below)
 *   "output": "report-filename",   // output filename (without .html)
 *   "exclude_users": ["bot-username", "service-account"],  // optional, list of usernames to exclude
 *   "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],  // optional, best to worst
 *   "zone_multipliers": [2.0, 1.3, 0.6] // optional, zone cut points as multiples of the team median score
 * }
 *
 * from_date/to_date semantics: omitting both dates yields the standard in-page interval
 * tabs (week / month / quarter / half-year / report half-year / all time, default "month").
 * Giving at least one date switches the report to retro mode: the page contains a single
 * custom tab covering exactly the requested window; an omitted boundary stays open
 * (from ReportInterval.ALL_TIME_START, i.e. 2000-01-01, or until today). A lone
 * from_date or to_date is honoured the same way as the pair.
 *
 * Output:
 * - HTML report in reports/$output.html
 * - CSV summary in summary/$date $output.csv (default interval, or the retro window)
 * - JSON artifact in reports/$output.json with per-interval data for the page's client-side JS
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

        // Interval windows: ANY explicitly declared date bound yields a single CUSTOM
        // tab with the requested range (a missing bound stays open - all-time sentinel
        // / today), otherwise the standard in-page intervals.
        val windows = ReportIntervals.windowsFor(fromDate, toDate)

        // Collect full stats with user filter. One GetFullUserStats call per window.
        // The MR LIST is fetched from the API on every call (getAll with date filters
        // never takes the cache early-return path; the MR cache is only refilled along
        // the way), while discussions/approvals of merged/closed MRs come from the
        // ObjectBox cache. Opened MRs are effectively uncached (getWithChanges does not
        // cache them at all, discussions/approvals use a 1h TTL), so every window
        // containing opened MRs re-fetches them from the API. Accepted trade-off for a
        // monthly run; the alternative is a collect/aggregate refactor of the 537-line
        // GetFullUserStats.
        val getFullUserStats = useCaseFactory.getFullUserStats(userFilter)
        val statsByInterval = windows.map { window ->
            window to getFullUserStats(projectId, window.start.toString(), window.end.toString())
        }

        // Generate HTML
        val title = actionName ?: "GitLab User Statistics"
        useCaseFactory.generateUserStatsHtml(output, statsByInterval, title, zoneNames, zoneMultipliers)

        // Default interval: "month" (the page's default tab); retro reports have a
        // single custom window which is then the default.
        val defaultWindow = ReportIntervals.defaultWindow(windows)
        val defaultEntry = statsByInterval.first { it.first === defaultWindow }

        // CSV summary mirrors the default interval
        useCaseFactory.writeFullStatsToFile(output, defaultEntry.second, zoneNames = zoneNames, zoneMultipliers = zoneMultipliers)

        // Register report in registry (dateRange = default interval window)
        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = DateRange(defaultEntry.first.start, defaultEntry.first.end),
            category = ReportCategory.USER_STATS,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: this.name} done! Generated: reports/$output.html")
    }
}
