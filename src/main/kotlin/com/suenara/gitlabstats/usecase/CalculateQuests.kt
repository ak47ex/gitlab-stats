package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.*
import java.time.LocalDate

/**
 * Adapter to make UserFullStats compatible with QuestUserStats interface.
 */
private class UserFullStatsAdapter(
    private val stats: GetFullUserStats.UserFullStats
) : QuestUserStats {
    override val mrMerged: Long get() = stats.mrMerged
    override val threads: Long get() = stats.threads
    override val threadsOnOthersMr: Long get() = stats.threadsOnOthersMr
    override val threadsReceivedOnMr: Long get() = stats.threadsReceivedOnMr
    override val comments: Long get() = stats.comments
    override val approves: Long get() = stats.approves
    override val avgMrLifetimeHours: Long get() = stats.avgMrLifetimeHours
    override val qualityScore: Double get() = stats.qualityScore
    override val locTotal: Long get() = stats.locTotal
    override val dailyActivity: Map<LocalDate, Int> get() = stats.dailyActivity
}

/**
 * Calculates quest progress for users based on their statistics.
 */
class CalculateQuests {

    /**
     * Calculate quest status for a single user.
     */
    operator fun invoke(stats: GetFullUserStats.UserFullStats): UserQuestStatus {
        val adapter = UserFullStatsAdapter(stats)
        val quests = Quest.ALL.map { quest ->
            val completed = quest.condition.check(adapter)
            val progress = quest.condition.getProgress(adapter)
            val progressText = quest.condition.getProgressText(adapter)

            UserQuest(
                quest = quest,
                completed = completed,
                completedAt = if (completed) LocalDate.now() else null,
                progress = progress,
                progressText = progressText
            )
        }

        val completedCount = quests.count { it.completed }
        val totalXpEarned = quests.filter { it.completed }.sumOf { it.quest.xpReward }

        return UserQuestStatus(
            user = stats.user,
            quests = quests,
            completedCount = completedCount,
            totalXpEarned = totalXpEarned
        )
    }

    /**
     * Calculate quest status for multiple users.
     */
    operator fun invoke(allStats: Collection<GetFullUserStats.UserFullStats>): List<UserQuestStatus> {
        return allStats.map { invoke(it) }
    }

    /**
     * Get quests filtered by period.
     */
    fun getQuestsByPeriod(period: QuestPeriod): List<Quest> {
        return Quest.ALL.filter { it.period == period }
    }

    /**
     * Check if a quest was already completed in a previous period.
     * Used for period-based quests (weekly/monthly).
     */
    fun wasCompletedInPeriod(
        userId: Long,
        questId: String,
        periodStart: LocalDate,
        periodEnd: LocalDate
    ): Boolean {
        // Simplified - always return false to recalculate
        return false
    }

    /**
     * Get quest completion statistics.
     */
    fun getCompletionStats(allStatuses: List<UserQuestStatus>): Map<String, Int> {
        val completionCounts = mutableMapOf<String, Int>()
        Quest.ALL.forEach { quest ->
            completionCounts[quest.id] = allStatuses.count { status ->
                status.quests.any { it.quest.id == quest.id && it.completed }
            }
        }
        return completionCounts
    }

    /**
     * Find users who completed a specific quest.
     */
    fun findCompleters(allStatuses: List<UserQuestStatus>, questId: String): List<User> {
        return allStatuses.filter { status ->
            status.quests.any { it.quest.id == questId && it.completed }
        }.map { it.user }
    }

    /**
     * Get the most popular quests (most completions).
     */
    fun getMostPopularQuests(allStatuses: List<UserQuestStatus>, limit: Int = 5): List<Pair<Quest, Int>> {
        return Quest.ALL.map { quest ->
            quest to allStatuses.count { status ->
                status.quests.any { it.quest.id == quest.id && it.completed }
            }
        }.sortedByDescending { it.second }.take(limit)
    }

    /**
     * Get quests near completion (progress >= 80% but not completed).
     */
    fun getQuestsNearCompletion(status: UserQuestStatus): List<UserQuest> {
        return status.quests.filter { !it.completed && it.progress >= 0.8 }
    }
}
