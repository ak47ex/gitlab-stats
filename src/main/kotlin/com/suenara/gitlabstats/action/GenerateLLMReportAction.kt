package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.llm.*
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.serialization.json.*
import java.time.LocalDate

/**
 * Action to generate LLM-powered reports.
 *
 * JSON configuration:
 * {
 *   "action": "generate_llm_report",
 *   "name": "AI Report",
 *   "project_name": "Android App",  // optional display name for navigation
 *   "report_type": "weekly_summary" | "user_feedback" | "team_health" | "retrospective",
 *   "project": "project-name" or 123,
 *   "from_date": "2024-03-01",
 *   "to_date": "2024-03-31",
 *   "users": ["user1"],        // optional, for user_feedback type
 *   "output": "report-filename",
 *   "llm": {
 *     "provider": "openai",
 *     "api_key": "${OPENAI_API_KEY}",    // env var reference
 *     "model": "gpt-4o-mini",
 *     "base_url": "https://api.openai.com/v1"  // optional, for custom endpoints
 *   }
 * }
 */
class GenerateLLMReportAction(
    private val useCaseFactory: UseCaseFactory
) : ReportGeneratingAction {
    override val name: String = "generate_llm_report"

    private var reportRegistry: ReportRegistry? = null

    override fun setReportRegistry(registry: ReportRegistry) {
        this.reportRegistry = registry
    }

    override suspend fun run(declaration: JsonObject) {
        val actionName = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${actionName ?: name}")

        // Parse configuration
        val reportType = parseReportType(declaration["report_type"]?.jsonPrimitive?.content)
        val project = requireNotNull(declaration["project"]) {
            "\"project\" is required for action. It could be id: Int or name: String"
        }

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content
        val toDate = declaration["to_date"]?.jsonPrimitive?.content
        val output = declaration["output"]?.jsonPrimitive?.content ?: "llm-report"
        val projectName = declaration["project_name"]?.jsonPrimitive?.content

        // Parse LLM config
        val llmConfigJson = declaration["llm"]?.jsonObject
            ?: throw IllegalArgumentException("\"llm\" configuration is required")

        val llmConfig = LLMConfig.fromJson(
            llmConfigJson.mapValues { it.value.jsonPrimitive.content }
        )

        // Validate config
        val errors = llmConfig.validate()
        if (errors.isNotEmpty()) {
            throw IllegalArgumentException("LLM config errors: ${errors.joinToString(", ")}")
        }

        // Create LLM client and test connection BEFORE fetching data
        val client = createClient(llmConfig)
        L.info("Testing LLM API connection...")
        val testResult = testConnection(client)
        if (!testResult.success) {
            L.error("LLM API connection failed: ${testResult.errorMessage}")
            throw LLMException("LLM API connection test failed: ${testResult.errorMessage}")
        }
        L.info("LLM API connection successful")

        // Parse users filter if provided
        val users = (declaration["users"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet() ?: emptySet()

        // Get project ID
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

        // Collect stats (only after connection test passed)
        L.info("Collecting user statistics...")
        val allStats = useCaseFactory.getFullUserStats(projectId, fromDate, toDate)

        // Filter users if specified
        val stats = if (users.isNotEmpty()) {
            allStats.filter { it.user.username in users }
        } else {
            allStats
        }

        // Calculate quests
        L.info("Calculating quests...")
        // Same reason as in GenerateGamificationReportAction: anchor the windows to the requested
        // to_date, not to the latest date the data happens to contain.
        val questStatuses = useCaseFactory.calculateQuests(stats, toDate?.let { LocalDate.parse(it) })

        // Calculate team achievements
        L.info("Calculating team achievements...")
        val teamAchievements = useCaseFactory.calculateTeamAchievements(stats)

        // Parse date range
        val dateRange = if (fromDate != null && toDate != null) {
            LocalDate.parse(fromDate) to LocalDate.parse(toDate)
        } else {
            val allDates = stats.flatMap { it.dailyActivity.keys }
            (allDates.minOrNull() ?: LocalDate.now().minusMonths(1)) to (allDates.maxOrNull() ?: LocalDate.now())
        }

        // Generate report
        val generator = LLMReportGenerator(client)
        val title = actionName ?: "LLM Report"

        val file = generator.generateAndSave(
            type = reportType,
            stats = stats,
            questStatuses = questStatuses,
            teamAchievements = teamAchievements,
            dateRange = dateRange,
            outputFileName = output,
            title = title
        )

        // Register report in registry
        val reportDateRange = DateRange(dateRange.first, dateRange.second)
        val projectDisplayName = projectName ?: "Project $projectId"

        reportRegistry?.register(
            name = title,
            actionType = name,
            outputFileName = output,
            projectIds = listOf(projectId),
            projectNames = mapOf(projectId to projectDisplayName),
            dateRange = reportDateRange,
            category = ReportCategory.LLM_REPORT
        )

        L.info("${actionName ?: name} done! Generated: ${file.absolutePath}")
    }

    private fun parseReportType(type: String?): ReportType {
        return when (type?.lowercase()) {
            "user_feedback", "user-feedback" -> ReportType.USER_FEEDBACK
            "weekly_summary", "weekly-summary" -> ReportType.WEEKLY_SUMMARY
            "retrospective" -> ReportType.RETROSPECTIVE
            "team_health", "team-health" -> ReportType.TEAM_HEALTH
            null -> ReportType.WEEKLY_SUMMARY
            else -> throw IllegalArgumentException("Unknown report type: $type")
        }
    }

    private fun createClient(config: LLMConfig): LLMClient {
        return when (config.provider.lowercase()) {
            "ollama", "lmstudio" -> OllamaClient(config)
            else -> OpenAICompatibleClient(config)
        }
    }

    private suspend fun testConnection(client: LLMClient): ConnectionTestResult {
        return when (client) {
            is OpenAICompatibleClient -> client.testConnectionWithDetails()
            is OllamaClient -> client.testConnectionWithDetails()
            else -> ConnectionTestResult(success = false, errorMessage = "Unknown client type")
        }
    }
}
