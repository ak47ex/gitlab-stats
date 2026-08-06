package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.*
import java.time.LocalDate

/**
 * Adapts a slice of [GetFullUserStats.UserFullStats] - counters already narrowed down to a
 * quest's own window (see [CalculateQuests.slice]) - to the [QuestUserStats] contract.
 *
 * Values that cannot be sliced per-day at all (avgMrLifetimeHours, qualityScore, locTotal in the
 * ONE_TIME case) are passed through as already-computed numbers rather than counters, since the
 * slicing happens before this adapter is built.
 */
private class SlicedUserStatsAdapter(
    override val mrMerged: Long,
    override val threads: Long,
    override val threadsOnOthersMr: Long,
    override val threadsReceivedOnMr: Long,
    override val comments: Long,
    override val approves: Long,
    override val avgMrLifetimeHours: Long,
    override val qualityScore: Double,
    override val locTotal: Long,
    override val dailyActivity: Map<LocalDate, Int>,
    override val lateNightActivityCount: Long,
    override val periodEnd: LocalDate
) : QuestUserStats

/**
 * Calculates quest progress for users based on their statistics.
 *
 * Quests are checked against their own window inside the report period, not against the
 * cumulative report-period totals (plan warm-yawning-kazoo.md, priority 3.3):
 * - WEEKLY quests look only at the last 7 days of the report period;
 * - MONTHLY quests look only at the last 30 days;
 * - ONE_TIME quests look at the whole report period (the cumulative stats already are that).
 *
 * The per-day breakdown needed to slice WEEKLY/MONTHLY windows comes from
 * [GetFullUserStats.UserFullStats.dailyActivityByType], [GetFullUserStats.UserFullStats.dailyLoc]
 * and [GetFullUserStats.UserFullStats.dailyMrLifetimeHours] - all already collected during stats
 * gathering, so no extra persistence between runs is needed to get real periodicity: a report
 * for a past period only ever sees dates up to its own periodEnd, so streaks and windows computed
 * from it are correct for that period without remembering anything from previous runs.
 *
 * Not persisted to storage/UserQuestData.kt / storage/DeveloperXPData.kt on purpose: those
 * entities exist for cross-run history (e.g. "was this quest already completed in an earlier
 * report"), which is a different problem from "compute the right window inside one run" that
 * this class solves. Wiring them up would add ObjectBox read/write paths and a migration story
 * for no accuracy gain here - revisit if a future feature needs completion history across runs.
 */
class CalculateQuests {

    /**
     * Calculate quest status for a single user.
     *
     * Pass [reportPeriodEnd] whenever the caller knows the report's `to_date`: deriving it from the
     * data instead lets a single MR merged after the requested end date shift every window, for
     * every player, because merge dates are not re-checked against the range.
     */
    operator fun invoke(
        stats: GetFullUserStats.UserFullStats,
        reportPeriodEnd: LocalDate? = null
    ): UserQuestStatus =
        calculate(stats, reportPeriodEnd ?: periodEnd(listOf(stats)))

    /**
     * Calculate quest status for multiple users. See the single-user overload for [reportPeriodEnd].
     */
    operator fun invoke(
        allStats: Collection<GetFullUserStats.UserFullStats>,
        reportPeriodEnd: LocalDate? = null
    ): List<UserQuestStatus> {
        val sharedPeriodEnd = reportPeriodEnd ?: periodEnd(allStats)
        return allStats.map { calculate(it, sharedPeriodEnd) }
    }

    private fun calculate(stats: GetFullUserStats.UserFullStats, reportPeriodEnd: LocalDate): UserQuestStatus {
        val quests = Quest.ALL.map { quest ->
            val adapter = slice(stats, quest.period, reportPeriodEnd)
            val completed = quest.condition.check(adapter)
            val progress = quest.condition.getProgress(adapter)
            val progressText = quest.condition.getProgressText(adapter)

            UserQuest(
                quest = quest,
                completed = completed,
                completedAt = if (completed) reportPeriodEnd else null,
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
     * Report period end = the last date with any recorded activity across the whole cohort
     * being checked (falls back to today when nobody has any dated activity, e.g. an empty
     * report). Shared across all users of one report so everybody's windows line up.
     */
    private fun periodEnd(allStats: Collection<GetFullUserStats.UserFullStats>): LocalDate {
        return allStats.flatMap { it.dailyActivity.keys }.maxOrNull() ?: LocalDate.now()
    }

    /**
     * Narrows [stats] down to the window implied by [period], ending at [reportPeriodEnd].
     */
    private fun slice(
        stats: GetFullUserStats.UserFullStats,
        period: QuestPeriod,
        reportPeriodEnd: LocalDate
    ): QuestUserStats {
        if (period == QuestPeriod.ONE_TIME || period == QuestPeriod.DAILY) {
            // Whole report period: the cumulative counters already are that window.
            return SlicedUserStatsAdapter(
                mrMerged = stats.mrMerged,
                threads = stats.threads,
                threadsOnOthersMr = stats.threadsOnOthersMr,
                threadsReceivedOnMr = stats.threadsReceivedOnMr,
                comments = stats.comments,
                approves = stats.approves,
                avgMrLifetimeHours = stats.avgMrLifetimeHours,
                qualityScore = stats.qualityScore,
                locTotal = stats.locTotal,
                dailyActivity = stats.dailyActivity,
                lateNightActivityCount = stats.lateNightActivityCount,
                periodEnd = reportPeriodEnd
            )
        }

        val windowStart = when (period) {
            QuestPeriod.WEEKLY -> reportPeriodEnd.minusDays(6)
            QuestPeriod.MONTHLY -> reportPeriodEnd.minusDays(29)
            else -> reportPeriodEnd
        }
        val inWindow = { date: LocalDate -> !date.isBefore(windowStart) && !date.isAfter(reportPeriodEnd) }

        val windowedDailyActivity = stats.dailyActivity.filterKeys(inWindow)
        val byType = stats.dailyActivityByType.filterKeys(inWindow).values

        val mrMerged = byType.sumOf { (it[ActivityType.MR_MERGED] ?: 0).toLong() }
        val threads = byType.sumOf { (it[ActivityType.THREAD_CREATED] ?: 0).toLong() }
        val threadsOnOthersMr = byType.sumOf { (it[ActivityType.THREADS_ON_OTHERS_MR] ?: 0).toLong() }
        val threadsReceivedOnMr = byType.sumOf { (it[ActivityType.THREADS_RECEIVED] ?: 0).toLong() }
        val comments = byType.sumOf { (it[ActivityType.COMMENT] ?: 0).toLong() }
        val approves = byType.sumOf { (it[ActivityType.APPROVE] ?: 0).toLong() }

        val lifetimeSamples = stats.dailyMrLifetimeHours.filterKeys(inWindow).values.flatten()
        val avgMrLifetimeHours = if (lifetimeSamples.isNotEmpty()) lifetimeSamples.average().toLong() else 0L

        val locTotal = stats.dailyLoc.filterKeys(inWindow).values.sum()

        val qualityScore = if (mrMerged == 0L) 0.0 else {
            val ratio = threadsReceivedOnMr.toDouble() / mrMerged.toDouble()
            (100.0 - ratio / XPConfig.QUALITY_THREADS_PER_MR_SENSITIVITY * 100.0).coerceIn(0.0, 100.0)
        }

        // No per-window late-night breakdown is collected (lateNightActivityCount is a plain
        // running total, not a dailyActivityByType entry) - not a problem in practice, since
        // night_shift is the only quest reading this field and it is ONE_TIME, so it is always
        // checked through the whole-period branch above, never through this window slice.
        val lateNightActivityCount = 0L

        return SlicedUserStatsAdapter(
            mrMerged = mrMerged,
            threads = threads,
            threadsOnOthersMr = threadsOnOthersMr,
            threadsReceivedOnMr = threadsReceivedOnMr,
            comments = comments,
            approves = approves,
            avgMrLifetimeHours = avgMrLifetimeHours,
            qualityScore = qualityScore,
            locTotal = locTotal,
            dailyActivity = windowedDailyActivity,
            lateNightActivityCount = lateNightActivityCount,
            periodEnd = reportPeriodEnd
        )
    }

    /**
     * Get quests filtered by period.
     */
    fun getQuestsByPeriod(period: QuestPeriod): List<Quest> {
        return Quest.ALL.filter { it.period == period }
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
