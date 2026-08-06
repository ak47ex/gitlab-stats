package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.BotUserFilter
import com.suenara.gitlabstats.usecase.CompositeUserFilter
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

        // Collect full stats
        L.info("Collecting user statistics...")
        val getFullUserStats = useCaseFactory.getFullUserStats(userFilter)
        val stats = getFullUserStats(projectId, fromDate, toDate)

        // Calculate quests
        L.info("Calculating quests...")
        // Anchor quest windows to the requested to_date rather than to whatever the data happens
        // to contain: merge dates are not re-checked against the range, so one MR merged later
        // would otherwise shift every window for every player.
        val questPeriodEnd = toDate?.let { LocalDate.parse(it) }
        val questStatuses = useCaseFactory.calculateQuests(stats, questPeriodEnd)

        // Calculate team achievements
        L.info("Calculating team achievements...")
        val teamAchievements = useCaseFactory.calculateTeamAchievements(stats)

        // Parse date range
        val dateRange = if (fromDate != null && toDate != null) {
            LocalDate.parse(fromDate) to LocalDate.parse(toDate)
        } else null

        // Generate gamification report
        L.info(if (generateProfiles) "Generating gamification report and player profiles..." else "Generating gamification report...")
        val title = actionName ?: "Gamification Report"
        useCaseFactory.generateGamificationReport(output, stats, questStatuses, teamAchievements, title, dateRange, generateProfiles)

        // Report is registered but player profile pages are not (see
        // GenerateGamificationReport.generateProfilePage doc comment): they are linked directly
        // from this report's player cards instead, so dozens of per-player pages don't bloat the
        // cross-report navigation menu injected into every other report by InjectReportNavigation.
        val reportDateRange = dateRange?.let { DateRange(it.first, it.second) }
        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = reportDateRange,
            category = ReportCategory.GAMIFICATION,
            excludeUsers = excludeUsers
        )

        L.info("${actionName ?: name} done! Generated: reports/$output.html")
    }
}
