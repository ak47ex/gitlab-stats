package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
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
 *   "from_date": "2024-03-01",
 *   "to_date": "2024-03-31",
 *   "output": "gamification-report",
 *   "exclude_users": ["bot-username"]
 * }
 */
class GenerateGamificationReportAction(
    private val useCaseFactory: UseCaseFactory
) : Action {
    override val name: String = "generate_gamification_report"

    override suspend fun run(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: name}")

        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "gamification-report"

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
        val questStatuses = useCaseFactory.calculateQuests(stats)

        // Calculate team achievements
        L.info("Calculating team achievements...")
        val teamAchievements = useCaseFactory.calculateTeamAchievements(stats)

        // Parse date range
        val dateRange = if (fromDate != null && toDate != null) {
            LocalDate.parse(fromDate) to LocalDate.parse(toDate)
        } else null

        // Generate gamification report
        L.info("Generating gamification report...")
        val title = actionName ?: "Gamification Report"
        useCaseFactory.generateGamificationReport(output, stats, questStatuses, teamAchievements, title, dateRange)

        L.info("${actionName ?: name} done! Generated: reports/$output.html")
    }
}
