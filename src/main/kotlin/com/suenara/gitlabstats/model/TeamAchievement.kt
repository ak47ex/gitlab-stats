package com.suenara.gitlabstats.model

/**
 * Team achievement types.
 * These are collective achievements that require team effort.
 */
enum class TeamAchievement(
    val id: String,
    val displayName: String,
    val icon: String,
    val description: String,
    val color: String
) {
    WELL_OILED_MACHINE(
        id = "well_oiled_machine",
        displayName = "Отлаженный механизм",
        icon = "⚙️",
        description = "Среднее время MR < 8 часов",
        color = "#4CAF50"
    ),
    CODE_REVIEW_NINJAS(
        id = "code_review_ninjas",
        displayName = "Ниндзя ревью",
        icon = "🥷",
        description = "100% MR покрыто ревью",
        color = "#2196F3"
    ),
    QUALITY_GATE(
        id = "quality_gate",
        displayName = "Вратарь качества",
        icon = "🧱",
        description = "Нет MR с >20 тредами",
        color = "#9C27B0"
    ),
    SPRINT_HEROES(
        id = "sprint_heroes",
        displayName = "Герои спринта",
        icon = "🦸",
        description = "Все MR вмёржены вовремя (среднее < 24ч)",
        color = "#FF9800"
    ),
    HIGH_VELOCITY(
        id = "high_velocity",
        displayName = "Высокая скорость",
        icon = "🚀",
        description = "Более 20 MR за период",
        color = "#F44336"
    ),
    ZERO_BUG_POLICY(
        id = "zero_bug_policy",
        displayName = "Zero Bug Policy",
        icon = "🐛",
        description = "Средний quality score > 90%",
        color = "#00BCD4"
    ),
    COLLABORATION_KINGS(
        id = "collaboration_kings",
        displayName = "Короли коллаборации",
        icon = "👑",
        description = "Каждый получил ревью от 3+ человек",
        color = "#FFD700"
    ),
    ACTIVE_TEAM(
        id = "active_team",
        displayName = "Активная команда",
        icon = "💪",
        description = "Все участники активны (streak > 1)",
        color = "#E91E63"
    ),
    CODE_WIZARDS(
        id = "code_wizards",
        displayName = "Мастера кода",
        icon = "🧙",
        description = "Всего написано 50,000+ LOC",
        color = "#673AB7"
    ),
    REVIEW_CHAMPIONS(
        id = "review_champions",
        displayName = "Чемпионы ревью",
        icon = "🏆",
        description = "500+ аппрувов за период",
        color = "#FFC107"
    );

    companion object {
        /**
         * Find achievement by ID.
         */
        fun fromId(id: String): TeamAchievement? = entries.find { it.id == id }
    }
}

/**
 * Team achievement with achieved status.
 */
data class TeamAchievementStatus(
    val achievement: TeamAchievement,
    val achieved: Boolean,
    val progress: Double,
    val progressText: String,
    val value: Double
)

/**
 * Complete team statistics for achievement calculation.
 */
data class TeamStatsForAchievements(
    val avgMrLifetimeHours: Double,
    val totalMrs: Int,
    val mergedMrs: Int,
    val mrWithReviewCount: Int,
    val mrReviewCoverage: Double,
    val mrsWithHighThreads: Int,
    val avgQualityScore: Double,
    val totalLoc: Long,
    val totalApproves: Long,
    val totalThreads: Long,
    val activeMemberCount: Int,
    val totalMemberCount: Int,
    val minStreak: Int,
    val avgStreak: Double
)

/**
 * Team achievements result.
 */
data class TeamAchievementsResult(
    val achievements: List<TeamAchievementStatus>,
    val teamStats: TeamStatsForAchievements,
    val achievedCount: Int,
    val teamLevel: Int
) {
    /**
     * Calculate team level based on achievements.
     */
    fun calculateTeamLevel(): Int {
        return achievedCount * 2 + (teamStats.avgQualityScore / 20).toInt()
    }
}
