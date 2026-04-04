package com.suenara.gitlabstats.llm

import com.suenara.gitlabstats.model.TeamAchievementsResult
import com.suenara.gitlabstats.model.UserQuestStatus
import com.suenara.gitlabstats.usecase.CalculateDeveloperXP
import com.suenara.gitlabstats.usecase.GetFullUserStats
import com.suenara.gitlabstats.util.StreakCalculator
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Report types for LLM generation.
 */
enum class ReportType {
    USER_FEEDBACK,
    WEEKLY_SUMMARY,
    RETROSPECTIVE,
    TEAM_HEALTH
}

/**
 * Builds prompts for different report types.
 */
class PromptBuilder {

    private val dateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy")

    /**
     * Build a prompt for the specified report type.
     */
    fun buildPrompt(
        type: ReportType,
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>? = null,
        teamAchievements: TeamAchievementsResult? = null,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any> = emptyMap()
    ): Pair<String, String> { // Returns (systemPrompt, userPrompt)
        return when (type) {
            ReportType.USER_FEEDBACK -> buildUserFeedbackPrompt(
                stats, questStatuses, dateRange, additionalContext
            )
            ReportType.WEEKLY_SUMMARY -> buildWeeklySummaryPrompt(
                stats, questStatuses, dateRange, additionalContext
            )
            ReportType.RETROSPECTIVE -> buildRetrospectivePrompt(
                stats, questStatuses, teamAchievements, dateRange, additionalContext
            )
            ReportType.TEAM_HEALTH -> buildTeamHealthPrompt(
                stats, teamAchievements, dateRange, additionalContext
            )
        }
    }

    /**
     * Build system prompt for a report type.
     */
    fun buildSystemPrompt(type: ReportType): String {
        return when (type) {
            ReportType.USER_FEEDBACK -> """
                Ты — опытный техлид и ментор, который даёт конструктивный фидбек разработчикам.
                Твой стиль: дружелюбный, но профессиональный. Ты хвалишь за достижения и даёшь конкретные рекомендации по улучшению.
                Используй эмодзи умеренно. Формат ответа: структурированный markdown с заголовками.
                В конце добавляй мотивирующее пожелание или совет.

                ВАЖНО: Отвечай ТОЛЬКО на русском языке. Не используй китайские иероглифы или другие языки.
                Для чеклистов используй markdown: [ ] невыполнено, [x] выполнено.
                Для таблиц используй стандартный markdown-формат.
            """.trimIndent()

            ReportType.WEEKLY_SUMMARY -> """
                Ты — Scrum Master, который готовит еженедельную сводку для команды.
                Твой стиль: информативный, позитивный, мотивирующий.
                Выделяй главные достижения и активности команды.
                Используй списки и эмодзи для визуальной привлекательности.

                ВАЖНО: Отвечай ТОЛЬКО на русском языке. Не используй китайские иероглифы или другие языки.
            """.trimIndent()

            ReportType.RETROSPECTIVE -> """
                Ты — опытный Agile-коуч, который проводит ретроспективу спринта.
                Твой стиль: аналитический, но конструктивный.
                Используй формат "Что прошло хорошо / Что можно улучшить / Действия".
                Фокусируйся на конкретных шагах, а не на абстракциях.

                ВАЖНО: Отвечай ТОЛЬКО на русском языке. Не используй китайские иероглифы или другие языки.
                Для чеклистов используй markdown: [ ] невыполнено, [x] выполнено.
            """.trimIndent()

            ReportType.TEAM_HEALTH -> """
                Ты — Engineering Manager, который анализирует здоровье команды.
                Твой стиль: data-driven, но с пониманием человеческого фактора.
                Анализируй метрики и давай рекомендации по улучшению процессов.
                Указывай на риски (burnout, перегрузки) и предлагай решения.

                ВАЖНО: Отвечай ТОЛЬКО на русском языке. Не используй китайские иероглифы или другие языки.
                Используй таблицы для наглядного представления данных.
            """.trimIndent()
        }
    }

    private fun buildUserFeedbackPrompt(
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>?,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any>
    ): Pair<String, String> {
        val systemPrompt = buildSystemPrompt(ReportType.USER_FEEDBACK)

        if (stats.isEmpty()) {
            return systemPrompt to "Нет данных о пользователях для анализа."
        }

        // Select top contributor by score if multiple users
        val targetUser = stats.maxByOrNull { it.score }
            ?: return systemPrompt to "Нет активных пользователей."

        val questStatus = questStatuses?.find { it.user.id == targetUser.user.id }

        val xp = CalculateDeveloperXP().invoke(targetUser)
        val streak = StreakCalculator.calculateCurrentStreak(targetUser.dailyActivity, LocalDate.now())

        // Calculate team averages for context
        val teamAvgMrs = stats.filter { it.mrMerged > 0 }.map { it.mrMerged }.average().let { if (it.isNaN()) 0.0 else it }
        val teamAvgLoc = stats.filter { it.locTotal > 0 }.map { it.locTotal.toDouble() }.average().let { if (it.isNaN()) 0.0 else it }
        val teamAvgThreads = stats.filter { it.threads > 0 }.map { it.threads.toDouble() }.average().let { if (it.isNaN()) 0.0 else it }
        val teamAvgApproves = stats.filter { it.approves > 0 }.map { it.approves.toDouble() }.average().let { if (it.isNaN()) 0.0 else it }
        val teamAvgQuality = stats.map { it.qualityScore }.average()
        val teamAvgMrLifetime = stats.filter { it.avgMrLifetimeHours > 0 }.map { it.avgMrLifetimeHours.toDouble() }.average().let { if (it.isNaN()) 0.0 else it }
        val activeUsers = stats.count { it.mrTotal > 0 || it.threads > 0 || it.approves > 0 }

        val userPrompt = """
            Проанализируй статистику разработчика за период с ${dateFormatter.format(dateRange.first)} по ${dateFormatter.format(dateRange.second)} и дай персональный фидбек.
            Сравнивай показатели разработчика со средними значениями команды, чтобы выделить сильные и слабые стороны в контексте команды.

            ## Разработчик: ${targetUser.user.name} (@${targetUser.user.username})

            ### Основные метрики (в скобках — среднее по команде):
            - **MR создано:** ${targetUser.mrOpened}
            - **MR вмёржено:** ${targetUser.mrMerged} (команда: ${String.format("%.1f", teamAvgMrs)})
            - **Файлов изменено:** ${targetUser.filesChanged}
            - **LOC:** +${targetUser.locAdded} / -${targetUser.locDeleted} (всего: ${targetUser.locTotal}, команда: ${String.format("%.0f", teamAvgLoc)})

            ### Качество кода:
            - **Quality Score:** ${String.format("%.1f", targetUser.qualityScore)}% (команда: ${String.format("%.1f", teamAvgQuality)}%)
            - **Тредов получено:** ${targetUser.threadsReceivedOnMr}
            - **Среднее время жизни MR:** ${if (targetUser.avgMrLifetimeHours > 0) "${targetUser.avgMrLifetimeHours} часов" else "н/д"} (команда: ${if (teamAvgMrLifetime > 0) "${String.format("%.0f", teamAvgMrLifetime)} часов" else "н/д"})

            ### Code Review:
            - **Тредов создано:** ${targetUser.threads} (команда: ${String.format("%.1f", teamAvgThreads)})
            - **Тредов на чужих MR:** ${targetUser.threadsOnOthersMr}
            - **Аппрувов:** ${targetUser.approves} (команда: ${String.format("%.1f", teamAvgApproves)})
            - **Комментариев:** ${targetUser.comments}

            ### Геймификация:
            - **Уровень:** ${xp.level} (${xp.developerClass.displayName})
            - **XP:** ${xp.xp}
            - **Текущий streak:** $streak дней
            - **Progress:** ${String.format("%.1f", xp.progressPercent)}% до следующего уровня

            ### Выполненные квесты:
            ${questStatus?.quests?.filter { it.completed }?.map { "- ${it.quest.icon} ${it.quest.name} (+${it.quest.xpReward} XP)" }?.joinToString("\n") ?: "Нет выполненных квестов"}

            ### Квесты близкие к выполнению (>80%):
            ${questStatus?.quests?.filter { !it.completed && it.progress >= 0.8 }?.map { "- ${it.quest.icon} ${it.quest.name}: ${it.progressText}" }?.joinToString("\n") ?: "Нет"}

            ### Контекст команды:
            - **Размер команды:** ${stats.size} человек
            - **Активных участников:** $activeUsers
            - **Рейтинг разработчика в команде:** ${stats.sortedByDescending { it.score }.indexOf(targetUser) + 1} место из ${stats.size}

            Дай рекомендации по:
            1. **Качество кода** — как уменьшить количество тредов, сравнение с командой
            2. **Скорость работы** — как оптимизировать время жизни MR
            3. **Командное взаимодействие** — участие в ревью, сравнение с командой
            4. **Личное развитие** — как достичь следующего уровня
            5. **Ближайшие цели** — какие квесты стоит выполнить
            6. **Сильные стороны** — где разработчик опережает команду
            7. **Зоны роста** — где отстаёт от команды
        """.trimIndent()

        return systemPrompt to userPrompt
    }

    private fun buildWeeklySummaryPrompt(
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>?,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any>
    ): Pair<String, String> {
        val systemPrompt = buildSystemPrompt(ReportType.WEEKLY_SUMMARY)

        val totalMrs = stats.sumOf { it.mrMerged }
        val totalLoc = stats.sumOf { it.locTotal }
        val totalThreads = stats.sumOf { it.threads }
        val totalApproves = stats.sumOf { it.approves }
        val avgQuality = stats.map { it.qualityScore }.average()

        val topContributors = stats.sortedByDescending { it.score }.take(3)
        val topReviewers = stats.sortedByDescending { it.approves + it.threads }.take(3)

        val completedQuests = questStatuses?.flatMap { it.quests.filter { q -> q.completed } }?.size ?: 0

        val userPrompt = """
            Подготовь еженедельную сводку для команды за период с ${dateFormatter.format(dateRange.first)} по ${dateFormatter.format(dateRange.second)}.

            ## Общая статистика команды:

            ### Активность:
            - **MR вмёржено:** $totalMrs
            - **LOC написано:** $totalLoc
            - **Тредов создано:** $totalThreads
            - **Аппрувов:** $totalApproves
            - **Средний Quality Score:** ${String.format("%.1f", avgQuality)}%

            ### Топ контрибьюторы (по Score):
            ${topContributors.mapIndexed { i, s -> "${i + 1}. ${s.user.name}: ${s.score} (MR: ${s.mrMerged}, LOC: ${s.locTotal})" }.joinToString("\n")}

            ### Топ ревьюверы:
            ${topReviewers.mapIndexed { i, s -> "${i + 1}. ${s.user.name}: ${s.approves + s.threads} активностей (${s.approves} аппрувов, ${s.threads} тредов)" }.joinToString("\n")}

            ### Квесты:
            - **Выполнено квестов:** $completedQuests

            ### Активность по дням:
            ${buildDailyActivitySummary(stats)}

            Сформируй сводку:
            1. **Главные достижения недели**
            2. **Активность команды**
            3. **Кто отличился** (с конкретными достижениями)
            4. **Зоны внимания** (если есть)
            5. **Цели на следующую неделю**
        """.trimIndent()

        return systemPrompt to userPrompt
    }

    private fun buildRetrospectivePrompt(
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>?,
        teamAchievements: TeamAchievementsResult?,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any>
    ): Pair<String, String> {
        val systemPrompt = buildSystemPrompt(ReportType.RETROSPECTIVE)

        val achievedTeamAchievements = teamAchievements?.achievements?.filter { it.achieved } ?: emptyList()
        val avgMrLifetime = stats.filter { it.avgMrLifetimeHours > 0 }.map { it.avgMrLifetimeHours }.average().let { if (it.isNaN()) 0.0 else it }
        val avgQuality = stats.map { it.qualityScore }.average()

        val userPrompt = """
            Проведи ретроспективу спринта за период с ${dateFormatter.format(dateRange.first)} по ${dateFormatter.format(dateRange.second)}.

            ## Командные метрики:

            - **MR вмёржено:** ${stats.sumOf { it.mrMerged }}
            - **Среднее время жизни MR:** ${String.format("%.1f", avgMrLifetime)} часов
            - **Средний Quality Score:** ${String.format("%.1f", avgQuality)}%
            - **Активных участников:** ${stats.count { it.mrTotal > 0 || it.threads > 0 }}/${stats.size}

            ## Командные достижения:
            ${if (achievedTeamAchievements.isEmpty()) "Нет достижений"
                else achievedTeamAchievements.map { "- ${it.achievement.icon} ${it.achievement.displayName}: ${it.progressText}" }.joinToString("\n")}

            ## Достижения, близкие к выполнению:
            ${teamAchievements?.achievements?.filter { !it.achieved && it.progress >= 0.7 }?.map { "- ${it.achievement.icon} ${it.achievement.displayName}: ${it.progressText}" }?.joinToString("\n") ?: "Нет"}

            ## Распределение активности:
            - **MR авторы:** ${stats.count { it.mrMerged > 0 }} человек
            - **Активные ревьюверы:** ${stats.count { it.approves > 0 || it.threads > 0 }} человек

            Сформируй ретроспективу по формату:
            ## ✅ Что прошло хорошо
            - ...

            ## 🔧 Что можно улучшить
            - ...

            ## 🎯 Действия на следующий спринт
            - ...

            ## 🏆 Достижения команды
            - ...
        """.trimIndent()

        return systemPrompt to userPrompt
    }

    private fun buildTeamHealthPrompt(
        stats: Collection<GetFullUserStats.UserFullStats>,
        teamAchievements: TeamAchievementsResult?,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any>
    ): Pair<String, String> {
        val systemPrompt = buildSystemPrompt(ReportType.TEAM_HEALTH)

        val activeUsers = stats.filter { it.mrTotal > 0 || it.threads > 0 || it.approves > 0 }
        val avgStreak = activeUsers.map {
            StreakCalculator.calculateCurrentStreak(it.dailyActivity, LocalDate.now())
        }.average().let { if (it.isNaN()) 0.0 else it }

        val overloadedUsers = stats.filter { it.mrMerged > 10 || it.locTotal > 10000 }
        val lowActivityUsers = stats.filter { it.mrTotal == 0L && it.threads == 0L && it.approves == 0L }
        val highQualityUsers = stats.filter { it.qualityScore >= 90.0 }

        val teamStats = teamAchievements?.teamStats

        val userPrompt = """
            Проанализируй здоровье команды за период с ${dateFormatter.format(dateRange.first)} по ${dateFormatter.format(dateRange.second)}.

            ## Метрики команды:

            ### Общая активность:
            - **Размер команды:** ${stats.size}
            - **Активных участников:** ${activeUsers.size} (${String.format("%.0f", activeUsers.size.toDouble() / stats.size * 100)}%)
            - **Средний streak:** ${String.format("%.1f", avgStreak)} дней

            ### Качество:
            - **Средний Quality Score:** ${String.format("%.1f", stats.map { it.qualityScore }.average())}%
            - **Среднее время MR:** ${teamStats?.avgMrLifetimeHours?.let { String.format("%.1f", it) } ?: "н/д"} часов

            ### Нагрузка:
            - **Перегруженные (>10 MR или >10k LOC):** ${overloadedUsers.size} человек
            - **Низкая активность:** ${lowActivityUsers.size} человек
            - **Высокое качество (>90%):** ${highQualityUsers.size} человек

            ### Риски:
            ${buildRiskAnalysis(overloadedUsers, lowActivityUsers, stats)}

            ### Рекомендации по командному уровню:
            - Текущий уровень команды: ${teamAchievements?.teamLevel ?: 0}
            - Достигнуто достижений: ${teamAchievements?.achievedCount ?: 0}/${teamAchievements?.achievements?.size ?: 0}

            Подготовь отчёт:
            1. **Общее состояние команды** (score 1-10)
            2. **Сильные стороны**
            3. **Зоны риска** (burnout, перегрузки, низкая активность)
            4. **Рекомендации по улучшению**
            5. **План действий** (приоритеты)
        """.trimIndent()

        return systemPrompt to userPrompt
    }

    private fun buildDailyActivitySummary(stats: Collection<GetFullUserStats.UserFullStats>): String {
        val allDates = stats.flatMap { it.dailyActivity.keys }.distinct().sorted()
        if (allDates.isEmpty()) return "Нет данных"

        return allDates.takeLast(7).joinToString("\n") { date ->
            val dayStats = stats.map { it.dailyActivity[date] ?: 0 }.sum()
            "- ${dateFormatter.format(date)}: $dayStats активностей"
        }
    }

    private fun buildRiskAnalysis(
        overloadedUsers: List<GetFullUserStats.UserFullStats>,
        lowActivityUsers: List<GetFullUserStats.UserFullStats>,
        allStats: Collection<GetFullUserStats.UserFullStats>
    ): String {
        val risks = mutableListOf<String>()

        if (overloadedUsers.isNotEmpty()) {
            risks.add("⚠️ **Риск burnout:** ${overloadedUsers.size} человек с высокой нагрузкой")
        }

        if (lowActivityUsers.isNotEmpty()) {
            risks.add("⚠️ **Низкая активность:** ${lowActivityUsers.size} человек без активности")
        }

        val avgMrLifetime = allStats.filter { it.avgMrLifetimeHours > 0 }.map { it.avgMrLifetimeHours }.average()
        if (avgMrLifetime > 48) {
            risks.add("⚠️ **Медленные MR:** среднее время ${String.format("%.0f", avgMrLifetime)} часов")
        }

        val avgQuality = allStats.map { it.qualityScore }.average()
        if (avgQuality < 70) {
            risks.add("⚠️ **Низкое качество:** средний score ${String.format("%.0f", avgQuality)}%")
        }

        return if (risks.isEmpty()) "✅ Критических рисков не выявлено" else risks.joinToString("\n")
    }
}
