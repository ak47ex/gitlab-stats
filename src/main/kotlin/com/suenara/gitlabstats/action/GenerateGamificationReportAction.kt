package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
import com.suenara.gitlabstats.usecase.GamificationSlice
import com.suenara.gitlabstats.usecase.ReportIntervals
import kotlinx.serialization.json.*

/**
 * Action to generate a comprehensive gamification report with XP, levels, quests, and team achievements.
 *
 * JSON configuration:
 * {
 *   "action": "generate_gamification_report",
 *   "name": "Gamification Report",
 *   "project": "project-name" or 123,
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",     // optional, ISO format (retro window start; see below)
 *   "to_date": "2024-03-31",       // optional, ISO format (retro window end; see below)
 *   "output": "gamification-report",
 *   "exclude_users": ["bot-username"],
 *   "generate_profiles": true  // optional, default false: also write a standalone page per player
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
 * - with generate_profiles: player pages in reports/$output-profile-<username>.html
 *   (only for the default interval; profile pages are not registered in ReportRegistry)
 */
class GenerateGamificationReportAction(
    private val useCaseFactory: UseCaseFactory
) : ReportGeneratingAction {
    override val name: String = "generate_gamification_report"

    private var reportRegistry: ReportRegistry? = null

    override fun setReportRegistry(registry: ReportRegistry) {
        this.reportRegistry = registry
    }

    override suspend fun run(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "gamification-report"
        val projectName = declaration["project_name"]?.jsonPrimitive?.content
        // Off by default: dozens of extra files per run are not always wanted (see
        // plan warm-yawning-kazoo.md, priority 3.2 / "Архитектурное требование").
        val generateProfiles = declaration["generate_profiles"]?.jsonPrimitive?.booleanOrNull ?: false

        // Parse exclude_users list
        val excludeUsers = (declaration["exclude_users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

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
        val userFilter = if (excludeUsers.isNotEmpty()) {
            CompositeUserFilter(listOf(
                BotUserFilter(),
                BotUserFilter(excludeUsers)
            ))
        } else {
            BotUserFilter()
        }

        // Interval windows: ANY explicitly declared date bound yields a single CUSTOM
        // tab with the requested range (a missing bound stays open - all-time sentinel
        // / today), otherwise the standard in-page intervals.
        val windows = ReportIntervals.windowsFor(fromDate, toDate)

        // Collect full stats per window. Same cost caveat as the user stats report: the
        // MR LIST is fetched from the API on every call (getAll with date filters never
        // takes the cache early-return path), while discussions/approvals of merged/closed
        // MRs come from the ObjectBox cache; opened MRs are effectively uncached and
        // re-fetched per window.
        L.info("Collecting user statistics...")
        val getFullUserStats = useCaseFactory.getFullUserStats(userFilter)
        val slices = windows.map { window ->
            val stats = getFullUserStats(projectId, window.start.toString(), window.end.toString())

            L.info("Calculating quests for ${window.interval.title}...")
            // Quest windows anchor to the END of the interval (existing questPeriodEnd
            // mechanism): merge dates are not re-checked against the range, so one MR
            // merged later would otherwise shift every window for every player.
            val questStatuses = useCaseFactory.calculateQuests(stats, window.end)

            L.info("Calculating team achievements for ${window.interval.title}...")
            val teamAchievements = useCaseFactory.calculateTeamAchievements(stats)

            GamificationSlice(window, stats, questStatuses, teamAchievements)
        }

        // Generate gamification report
        L.info(if (generateProfiles) "Generating gamification report and player profiles..." else "Generating gamification report...")
        val title = actionName ?: "Gamification Report"
        useCaseFactory.generateGamificationReport(output, slices, title, generateProfiles)

        // Default interval: "month" (the page's default tab); retro reports have a
        // single custom window which is then the default.
        val defaultSlice = slices.first { it.window === ReportIntervals.defaultWindow(windows) }

        // Report is registered but player profile pages are not (see
        // GenerateGamificationReport.generateProfilePage doc comment): they are linked directly
        // from this report's player cards instead, so dozens of per-player pages don't bloat the
        // cross-report navigation menu injected into every other report by InjectReportNavigation.
        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = DateRange(defaultSlice.window.start, defaultSlice.window.end),
            category = ReportCategory.GAMIFICATION,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: name} done! Generated: reports/$output.html")
    }
}
