package com.suenara.gitlabstats.model

/**
 * Developer class based on level.
 * Classes represent different stages of developer progression.
 */
enum class DeveloperClass(
    val displayName: String,
    val minLevel: Int,
    val icon: String,
    val color: String,
    val description: String
) {
    NOVICE("Новичок", 1, "🌱", "#90CAF9", "Только начинаешь путь разработчика"),
    INTERN("Стажёр", 3, "📖", "#80DEEA", "Изучаешь основы и набираешься опыта"),
    JUNIOR("Джуниор", 6, "💻", "#A5D6A7", "Самостоятельно решаешь типовые задачи"),
    MIDDLE("Мидл", 11, "🛠️", "#FFF59D", "Опытный разработчик, берёшь сложные задачи"),
    SENIOR("Сеньор", 16, "🎯", "#FFCC80", "Эксперт, ментор и архитектор решений"),
    TECHLEAD("Техлид", 21, "👑", "#EF9A9A", "Технический лидер команды"),
    ARCHITECT("Архитектор", 26, "🏛️", "#CE93D8", "Проектируешь системы на высоком уровне"),
    LEGEND("Легенда", 31, "⭐", "#FFD700", "Легенда разработки, вдохновляешь других");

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
