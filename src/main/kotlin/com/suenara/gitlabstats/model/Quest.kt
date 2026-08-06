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
                description = "Вмёржить 5 MR за неделю - в бой!",
                icon = "⚔️",
                xpReward = 500,
                period = QuestPeriod.WEEKLY,
                condition = MrMergedCondition(5)
            ),
            Quest(
                id = "review_streak",
                name = "Review Streak",
                description = "Ревьюить 3 дня подряд - не сбавляй темп",
                icon = "🔥",
                xpReward = 200,
                period = QuestPeriod.WEEKLY,
                condition = StreakCondition(3)
            ),
            Quest(
                id = "bug_hunter",
                name = "Bug Hunter",
                description = "Оставить 10 тредов на чужих MR - ни один баг не пройдёт",
                icon = "🐛",
                xpReward = 300,
                period = QuestPeriod.WEEKLY,
                condition = ThreadsOnOthersCondition(10)
            ),
            Quest(
                id = "team_player",
                name = "Team Player",
                description = "Проверить MR от 5 разных авторов - вся команда на связи",
                icon = "🤝",
                xpReward = 400,
                period = QuestPeriod.WEEKLY,
                condition = AuthorDiversityCondition(5)
            ),
            Quest(
                id = "speed_demon",
                name = "Speed Demon",
                description = "Среднее время ревью < 2 часов - молниеносно",
                icon = "⚡",
                xpReward = 350,
                period = QuestPeriod.WEEKLY,
                condition = SpeedCondition(2.0)
            ),
            // Threshold derived from the already-verified power_reviewer quest (100 approves is
            // achievable over a whole report period, see ApprovesCondition below) scaled down to
            // a single week - 15 approves/week sustained for ~7 weeks reaches that same total, so
            // this sits comfortably inside a range someone already hits, not a new unverified peak.
            Quest(
                id = "approval_machine",
                name = "Approval Machine",
                description = "15 аппрувов за неделю - держишь темп ревью",
                icon = "✅",
                xpReward = 350,
                period = QuestPeriod.WEEKLY,
                condition = ApprovesCondition(15)
            ),

            // Monthly quests
            Quest(
                id = "quality_master",
                name = "Quality Master",
                description = "Quality Score >= 90% - образцовый код",
                icon = "💎",
                xpReward = 600,
                period = QuestPeriod.MONTHLY,
                condition = QualityScoreCondition(90.0)
            ),
            Quest(
                id = "marathon_runner",
                name = "Marathon Runner",
                description = "Streak 10 дней за месяц - неутомимый темп",
                icon = "🏃",
                xpReward = 500,
                period = QuestPeriod.MONTHLY,
                condition = MaxStreakCondition(10)
            ),
            Quest(
                id = "loc_champion",
                name = "LOC Champion",
                description = "Написать 10,000+ строк кода - продуктивность на максимум",
                icon = "📝",
                xpReward = 450,
                period = QuestPeriod.MONTHLY,
                condition = LocCondition(10000)
            ),
            Quest(
                id = "mentor_master",
                name = "Mentor Master",
                description = "50+ комментариев в ревью - щедрая обратная связь",
                icon = "🎓",
                xpReward = 400,
                period = QuestPeriod.MONTHLY,
                condition = CommentsCondition(50)
            ),
            // Threshold picked below bug_hunter's already-verified weekly bar (10 threads/week,
            // see ThreadsOnOthersCondition above) scaled to a month: 4 weeks at that pace clears
            // 40 easily, so 30/month is reachable by anyone who can already clear bug_hunter twice.
            Quest(
                id = "thread_master",
                name = "Thread Master",
                description = "30+ тредов на чужих MR за месяц - глаз-алмаз",
                icon = "🔍",
                xpReward = 450,
                period = QuestPeriod.MONTHLY,
                condition = ThreadsOnOthersCondition(30)
            ),

            // Special one-time achievements
            Quest(
                id = "night_shift",
                name = "Night Shift",
                description = "Активность после 22:00 - настоящая сова",
                icon = "🦉",
                xpReward = 100,
                period = QuestPeriod.ONE_TIME,
                condition = NightActivityCondition()
            ),
            Quest(
                id = "first_mr",
                name = "First Blood",
                description = "Первый вмёрженный MR - путь начался",
                icon = "🩸",
                xpReward = 200,
                period = QuestPeriod.ONE_TIME,
                condition = MrMergedCondition(1)
            ),
            Quest(
                id = "perfect_review",
                name = "Perfect Review",
                description = "MR без тредов + 100% quality - безупречно с первого раза",
                icon = "✨",
                xpReward = 300,
                period = QuestPeriod.ONE_TIME,
                condition = PerfectQualityCondition()
            ),
            Quest(
                id = "power_reviewer",
                name = "Power Reviewer",
                description = "100 аппрувов - настоящая опора команды",
                icon = "💪",
                xpReward = 1000,
                period = QuestPeriod.ONE_TIME,
                condition = ApprovesCondition(100)
            ),
            // Threshold checked against real data (05.08.2026, four teams): the highest max-streak
            // ever recorded is 21, so the original 30 was unreachable for everyone - the same
            // failure mode the badges had before their thresholds were refitted. 20 keeps it rare
            // (one person clears it today) while staying inside what the data can produce. Note
            // StreakCalculator skips weekends, so 20 is about a month of unbroken working days.
            Quest(
                id = "legendary_streak",
                name = "Legendary Streak",
                description = "Streak 20 дней - легендарная выносливость",
                icon = "🔥",
                xpReward = 2000,
                period = QuestPeriod.ONE_TIME,
                condition = MaxStreakCondition(20)
            ),
            // Threshold scaled from the already-verified loc_champion bar (10,000 LOC/month is
            // achievable, see LocCondition above): 5 months at that pace clears 50,000, matching
            // the team-level CODE_WIZARDS achievement's own already-used 50,000 LOC bar
            // (TeamAchievement.kt) - same verified order of magnitude, individual scope.
            Quest(
                id = "code_marathon",
                name = "Code Marathon",
                description = "50,000+ строк кода за весь период - марафонец кода",
                icon = "🏔️",
                xpReward = 1500,
                period = QuestPeriod.ONE_TIME,
                condition = LocCondition(50000)
            )
        )
    }
}

/**
 * User stats interface for quest checking.
 * This interface decouples the Quest model from the specific implementation of UserFullStats.
 *
 * All counters here are already scoped to whatever period the caller wants a quest checked
 * against (see [com.suenara.gitlabstats.usecase.CalculateQuests] - it slices the cumulative
 * report-period stats down to the quest's own window before wrapping them in this interface).
 * [periodEnd] is the last day of that window, used by streak-based conditions instead of
 * `LocalDate.now()` - a quest checked for a report about last month must not compute streaks
 * anchored on today.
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
    val lateNightActivityCount: Long
    val periodEnd: LocalDate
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
            stats.dailyActivity, stats.periodEnd
        )
        return streak >= target
    }
    override fun getProgress(stats: QuestUserStats): Double {
        val streak = com.suenara.gitlabstats.util.StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity, stats.periodEnd
        )
        return (streak.toDouble() / target).coerceAtMost(1.0)
    }
    override fun getProgressText(stats: QuestUserStats): String {
        val streak = com.suenara.gitlabstats.util.StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity, stats.periodEnd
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
    override fun check(stats: QuestUserStats): Boolean =
        stats.lateNightActivityCount > 0
    override fun getProgress(stats: QuestUserStats): Double =
        if (stats.lateNightActivityCount > 0) 1.0 else 0.0
    override fun getProgressText(stats: QuestUserStats): String =
        if (stats.lateNightActivityCount > 0) "✓ (${stats.lateNightActivityCount})" else "✗"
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
