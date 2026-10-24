package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.IntervalWindow
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.model.ReportInterval
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
import com.suenara.gitlabstats.usecase.GamificationSlice
import com.suenara.gitlabstats.usecase.ReportIntervals
import kotlinx.serialization.json.*
import java.time.LocalDate

/**
 * Action to generate a comprehensive gamification report with XP, levels, quests, and team achievements.
 *
 * JSON configuration:
 * {
 *   "action": "generate_gamification_report",
 *   "name": "Gamification Report",
 *   "project": "project-name" or 123,
 *   "project_name": "Android App",  // optional display name for navigation
 *   "from_date": "2024-03-01",
 *   "to_date": "2024-03-31",
 *   "output": "gamification-report",
 *   "exclude_users": ["bot-username"],
 *   "generate_profiles": true  // optional, default false: also write a standalone page per player
 * }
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

        // Interval windows: an explicit from_date/to_date yields a single tab with
        // exactly that window (retro reports), otherwise the standard in-page intervals.
        val windows = if (fromDate != null && toDate != null) {
            listOf(IntervalWindow(ReportInterval.CUSTOM, LocalDate.parse(fromDate), LocalDate.parse(toDate)))
        } else {
            ReportIntervals.computeIntervalWindows(LocalDate.now())
        }

        // Collect full stats per window (same cost caveat as the user stats report:
        // merged/closed MR data comes from the ObjectBox cache, opened MRs are
        // effectively uncached and re-fetched per window).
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
        val defaultSlice = slices.firstOrNull { it.window.interval == ReportInterval.MONTH } ?: slices.first()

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
