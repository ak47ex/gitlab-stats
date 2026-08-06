package com.suenara.gitlabstats.model

/**
 * Developer class based on level.
 * Classes represent different stages of developer progression.
 *
 * minLevel thresholds fitted to the observed level distribution (614 records, four teams,
 * snapshots April-August 2026, analyzed 05.08.2026):
 * - top XP right now: 242105 -> level 16; team median: 26627 XP -> level 6;
 * - XP growth rate: +76054 over ~6 months (118 days of snapshots) for the top performer;
 * - projected top XP in ~6 months: ~318159 -> level 18.
 * Distribution across 68 people at the old thresholds put the top four classes (SENIOR and
 * above, minLevel 16/21/26/31) at 1/0/0/0 members - the same "unreachable badge" problem as
 * CURIOUS_CAT (see ReviewLeaderboardStats.kt). Rebalanced so ARCHITECT is reachable by today's
 * top performer and LEGEND becomes reachable in roughly six months, per product decision:
 *   NOVICE 1 (2), INTERN 3 (17), JUNIOR 5 (15), MIDDLE 7 (19), SENIOR 10 (5),
 *   TECHLEAD 12 (9), ARCHITECT 15 (1 - today's top), LEGEND 18 (0 now, ~6 months out).
 * Revisit if the team's real XP spread shifts materially (e.g. after XPConfig tuning).
 */
enum class DeveloperClass(
    val displayName: String,
    val minLevel: Int,
    val icon: String,
    val color: String,
    val description: String
) {
    NOVICE("Новичок", 1, "🌱", "#90CAF9", "Только начинаешь путь разработчика - каждый мастер был когда-то новичком"),
    INTERN("Стажёр", 3, "📖", "#80DEEA", "Изучаешь основы и набираешься опыта - прогресс уже заметен"),
    JUNIOR("Джуниор", 5, "💻", "#A5D6A7", "Самостоятельно решаешь типовые задачи - уверенный старт"),
    MIDDLE("Мидл", 7, "🛠️", "#FFF59D", "Опытный разработчик, берёшь сложные задачи не моргнув глазом"),
    SENIOR("Сеньор", 10, "🎯", "#FFCC80", "Эксперт, ментор и опора команды"),
    TECHLEAD("Техлид", 12, "👑", "#EF9A9A", "Технический лидер команды - за тобой идут"),
    ARCHITECT("Архитектор", 15, "🏛️", "#CE93D8", "Проектируешь системы на высоком уровне - вершина команды прямо сейчас"),
    LEGEND("Легенда", 18, "⭐", "#FFD700", "Легенда разработки - о таких слагают тимлидские байки");

    companion object {
        /**
         * Get developer class for a given level.
         */
        fun fromLevel(level: Int): DeveloperClass {
            return entries.lastOrNull { level >= it.minLevel } ?: NOVICE
        }
    }
}

/**
 * XP calculation result for a developer.
 */
data class DeveloperXP(
    val user: User,
    val xp: Long,
    val level: Int,
    val developerClass: DeveloperClass,
    val xpToNextLevel: Long,
    val progressPercent: Double, // Progress to next level (0-100)
    val breakdown: XPBreakdown
)

/**
 * Breakdown of XP by activity type.
 */
data class XPBreakdown(
    val mrMerged: Long,
    val locAdded: Long,
    val locDeleted: Long,
    val threadsReceived: Long, // Negative (penalty)
    val qualityBonus: Long,
    val streakBonus: Long,
    val approves: Long,
    val threads: Long,
    val comments: Long
) {
    val total: Long
        get() = mrMerged + locAdded + locDeleted + threadsReceived + qualityBonus + streakBonus + approves + threads + comments
}

/**
 * XP formula configuration.
 */
object XPConfig {
    // Base XP per MR merged
    const val XP_PER_MR_MERGED: Long = 100

    // XP per LOC (added)
    const val XP_PER_LOC_ADDED: Double = 0.01

    // XP per LOC (deleted) - refactoring is valuable too
    const val XP_PER_LOC_DELETED: Double = 0.005

    // Penalty per thread received on own MR (quality indicator)
    const val XP_PENALTY_PER_THREAD: Long = -5

    // Bonus multiplier for high quality score
    const val QUALITY_BONUS_MULTIPLIER: Double = 50.0

    // Sensitivity for qualityScore: threads received per merged MR at which quality hits 0.
    // Tuned against real data (06.07.26, 4 teams): threads-per-MR median 0.96-2.14,
    // observed max 8.47. Lower values collapse a third of a team onto 0 and lose all
    // resolution there (N=3.0 zeroed 8 of 24 people on Android); 9.0 covers the observed
    // range so nobody bottoms out. Revisit if the real spread shifts.
    const val QUALITY_THREADS_PER_MR_SENSITIVITY: Double = 9.0

    // Bonus per streak day
    const val XP_PER_STREAK_DAY: Long = 20

    // XP per approve given to others
    const val XP_PER_APPROVE: Long = 15

    // XP per thread created on others' MRs
    const val XP_PER_THREAD: Long = 25

    // XP per comment
    const val XP_PER_COMMENT: Long = 5

    // XP required per level (exponential growth)
    // Level N requires baseXP * N^1.5 XP
    const val BASE_XP_PER_LEVEL: Long = 500

    /**
     * Calculate total XP required to reach a level.
     */
    fun xpForLevel(level: Int): Long {
        if (level <= 1) return 0
        var total = 0L
        for (l in 2..level) {
            total += (BASE_XP_PER_LEVEL * Math.pow(l.toDouble(), 1.5)).toLong()
        }
        return total
    }

    /**
     * Calculate level from total XP.
     */
    fun levelFromXp(xp: Long): Int {
        var level = 1
        var totalXp = 0L
        while (true) {
            val nextLevelXp = (BASE_XP_PER_LEVEL * Math.pow((level + 1).toDouble(), 1.5)).toLong()
            if (totalXp + nextLevelXp > xp) break
            totalXp += nextLevelXp
            level++
            if (level > 50) break // Safety cap
        }
        return level
    }

    /**
     * Calculate XP remaining to next level.
     */
    fun xpToNextLevel(currentXp: Long): Long {
        val currentLevel = levelFromXp(currentXp)
        val xpForNextLevel = xpForLevel(currentLevel + 1)
        return xpForNextLevel - currentXp
    }

    /**
     * Calculate progress percentage to next level.
     */
    fun progressToNextLevel(currentXp: Long): Double {
        val currentLevel = levelFromXp(currentXp)
        val xpForCurrentLevel = xpForLevel(currentLevel)
        val xpForNextLevel = xpForLevel(currentLevel + 1)
        val xpInCurrentLevel = currentXp - xpForCurrentLevel
        val xpNeededForNext = xpForNextLevel - xpForCurrentLevel
        return (xpInCurrentLevel.toDouble() / xpNeededForNext.toDouble() * 100).coerceIn(0.0, 100.0)
    }
}
