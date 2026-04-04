package com.suenara.gitlabstats.model

import java.time.LocalDate

/**
 * Quest period for recurring challenges.
 */
enum class QuestPeriod {
    DAILY,
    WEEKLY,
    MONTHLY,
    ONE_TIME
}

/**
 * Quest definition with condition and reward.
 */
data class Quest(
    val id: String,
    val name: String,
    val description: String,
    val icon: String,
    val xpReward: Long,
    val period: QuestPeriod,
    val condition: QuestCondition
) {
    companion object {
        /**
         * All available quests.
         */
        val ALL: List<Quest> = listOf(
            // Weekly quests
            Quest(
                id = "code_warrior",
                name = "Code Warrior",
                description = "Вмёржить 5 MR за неделю",
                icon = "⚔️",
                xpReward = 500,
                period = QuestPeriod.WEEKLY,
                condition = MrMergedCondition(5)
            ),
            Quest(
                id = "review_streak",
                name = "Review Streak",
                description = "Ревьюить 3 дня подряд",
                icon = "🔥",
                xpReward = 200,
                period = QuestPeriod.WEEKLY,
                condition = StreakCondition(3)
            ),
            Quest(
                id = "bug_hunter",
                name = "Bug Hunter",
                description = "Оставить 10 тредов на чужих MR",
                icon = "🐛",
                xpReward = 300,
                period = QuestPeriod.WEEKLY,
                condition = ThreadsOnOthersCondition(10)
            ),
            Quest(
                id = "team_player",
                name = "Team Player",
                description = "Проверить MR от 5 разных авторов",
                icon = "🤝",
                xpReward = 400,
                period = QuestPeriod.WEEKLY,
                condition = AuthorDiversityCondition(5)
            ),
            Quest(
                id = "speed_demon",
                name = "Speed Demon",
                description = "Среднее время ревью < 2 часов",
                icon = "⚡",
                xpReward = 350,
                period = QuestPeriod.WEEKLY,
                condition = SpeedCondition(2.0)
            ),

            // Monthly quests
            Quest(
                id = "quality_master",
                name = "Quality Master",
                description = "Quality Score >= 90%",
                icon = "💎",
                xpReward = 600,
                period = QuestPeriod.MONTHLY,
                condition = QualityScoreCondition(90.0)
            ),
            Quest(
                id = "marathon_runner",
                name = "Marathon Runner",
                description = "Streak 10 дней за месяц",
                icon = "🏃",
                xpReward = 500,
                period = QuestPeriod.MONTHLY,
                condition = MaxStreakCondition(10)
            ),
            Quest(
                id = "loc_champion",
                name = "LOC Champion",
                description = "Написать 10,000+ строк кода",
                icon = "📝",
                xpReward = 450,
                period = QuestPeriod.MONTHLY,
                condition = LocCondition(10000)
            ),
            Quest(
                id = "mentor_master",
                name = "Mentor Master",
                description = "50+ комментариев в ревью",
                icon = "🎓",
                xpReward = 400,
                period = QuestPeriod.MONTHLY,
                condition = CommentsCondition(50)
            ),

            // Special one-time achievements
            Quest(
                id = "night_shift",
                name = "Night Shift",
                description = "Активность после 22:00",
                icon = "🦉",
                xpReward = 100,
                period = QuestPeriod.ONE_TIME,
                condition = NightActivityCondition()
            ),
            Quest(
                id = "first_mr",
                name = "First Blood",
                description = "Первый вмёрженный MR",
                icon = "🩸",
                xpReward = 200,
                period = QuestPeriod.ONE_TIME,
                condition = MrMergedCondition(1)
            ),
            Quest(
                id = "perfect_review",
                name = "Perfect Review",
                description = "MR без тредов + 100% quality",
                icon = "✨",
                xpReward = 300,
                period = QuestPeriod.ONE_TIME,
                condition = PerfectQualityCondition()
            ),
            Quest(
                id = "power_reviewer",
                name = "Power Reviewer",
                description = "100 аппрувов",
                icon = "💪",
                xpReward = 1000,
                period = QuestPeriod.ONE_TIME,
                condition = ApprovesCondition(100)
            ),
            Quest(
                id = "legendary_streak",
                name = "Legendary Streak",
                description = "Streak 30 дней",
                icon = "🔥",
                xpReward = 2000,
                period = QuestPeriod.ONE_TIME,
                condition = MaxStreakCondition(30)
            )
        )
    }
}

/**
 * User stats interface for quest checking.
 * This interface decouples the Quest model from the specific implementation of UserFullStats.
 */
interface QuestUserStats {
    val mrMerged: Long
    val threads: Long
    val threadsOnOthersMr: Long
    val threadsReceivedOnMr: Long
    val comments: Long
    val approves: Long
    val avgMrLifetimeHours: Long
    val qualityScore: Double
    val locTotal: Long
    val dailyActivity: Map<LocalDate, Int>
}

/**
 * Quest condition interface.
 */
interface QuestCondition {
    fun check(stats: QuestUserStats): Boolean
    fun getProgress(stats: QuestUserStats): Double
    fun getProgressText(stats: QuestUserStats): String
}

// Condition implementations

data class MrMergedCondition(val target: Long) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean = stats.mrMerged >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.mrMerged.toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.mrMerged}/$target MR"
}

data class StreakCondition(val target: Int) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean {
        val streak = com.suenara.gitlabstats.util.StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity, LocalDate.now()
        )
        return streak >= target
    }
    override fun getProgress(stats: QuestUserStats): Double {
        val streak = com.suenara.gitlabstats.util.StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity, LocalDate.now()
        )
        return (streak.toDouble() / target).coerceAtMost(1.0)
    }
    override fun getProgressText(stats: QuestUserStats): String {
        val streak = com.suenara.gitlabstats.util.StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity, LocalDate.now()
        )
        return "$streak/$target дней"
    }
}

data class ThreadsOnOthersCondition(val target: Long) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.threadsOnOthersMr >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.threadsOnOthersMr.toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.threadsOnOthersMr}/$target тредов"
}

data class AuthorDiversityCondition(val target: Int) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        (stats.threads + stats.approves) >= target
    override fun getProgress(stats: QuestUserStats): Double =
        ((stats.threads + stats.approves).toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.threads + stats.approves}/$target активностей"
}

data class SpeedCondition(val targetHours: Double) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.avgMrLifetimeHours > 0 && stats.avgMrLifetimeHours.toDouble() <= targetHours
    override fun getProgress(stats: QuestUserStats): Double =
        if (stats.avgMrLifetimeHours <= 0) 0.0
        else (targetHours / stats.avgMrLifetimeHours.toDouble()).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        if (stats.avgMrLifetimeHours <= 0) "н/д"
        else "${String.format("%.1f", stats.avgMrLifetimeHours.toDouble())}ч / ${targetHours}ч"
}

data class QualityScoreCondition(val target: Double) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.qualityScore >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.qualityScore / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${String.format("%.1f", stats.qualityScore)}% / ${target}%"
}

data class MaxStreakCondition(val target: Int) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean {
        val maxStreak = com.suenara.gitlabstats.util.StreakCalculator.calculateMaxStreak(stats.dailyActivity)
        return maxStreak >= target
    }
    override fun getProgress(stats: QuestUserStats): Double {
        val maxStreak = com.suenara.gitlabstats.util.StreakCalculator.calculateMaxStreak(stats.dailyActivity)
        return (maxStreak.toDouble() / target).coerceAtMost(1.0)
    }
    override fun getProgressText(stats: QuestUserStats): String {
        val maxStreak = com.suenara.gitlabstats.util.StreakCalculator.calculateMaxStreak(stats.dailyActivity)
        return "$maxStreak/$target дней"
    }
}

data class LocCondition(val target: Long) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.locTotal >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.locTotal.toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.locTotal}/$target LOC"
}

data class CommentsCondition(val target: Long) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.comments >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.comments.toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.comments}/$target комментариев"
}

class NightActivityCondition : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean {
        return stats.dailyActivity.isNotEmpty()
    }
    override fun getProgress(stats: QuestUserStats): Double =
        if (stats.dailyActivity.isNotEmpty()) 1.0 else 0.0
    override fun getProgressText(stats: QuestUserStats): String =
        if (stats.dailyActivity.isNotEmpty()) "✓" else "✗"
}

class PerfectQualityCondition : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.threadsReceivedOnMr == 0L && stats.qualityScore >= 100.0 && stats.mrMerged > 0
    override fun getProgress(stats: QuestUserStats): Double =
        if (check(stats)) 1.0 else 0.0
    override fun getProgressText(stats: QuestUserStats): String =
        if (check(stats)) "✓" else "Тредов: ${stats.threadsReceivedOnMr}, Quality: ${String.format("%.1f", stats.qualityScore)}%"
}

data class ApprovesCondition(val target: Long) : QuestCondition {
    override fun check(stats: QuestUserStats): Boolean =
        stats.approves >= target
    override fun getProgress(stats: QuestUserStats): Double =
        (stats.approves.toDouble() / target).coerceAtMost(1.0)
    override fun getProgressText(stats: QuestUserStats): String =
        "${stats.approves}/$target аппрувов"
}

/**
 * User's quest progress.
 */
data class UserQuest(
    val quest: Quest,
    val completed: Boolean,
    val completedAt: LocalDate?,
    val progress: Double,
    val progressText: String
)

/**
 * Complete quest status for a user.
 */
data class UserQuestStatus(
    val user: User,
    val quests: List<UserQuest>,
    val completedCount: Int,
    val totalXpEarned: Long
)
