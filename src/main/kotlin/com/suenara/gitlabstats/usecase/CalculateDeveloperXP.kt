package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.DeveloperClass
import com.suenara.gitlabstats.model.DeveloperXP
import com.suenara.gitlabstats.model.XPBreakdown
import com.suenara.gitlabstats.model.XPConfig
import com.suenara.gitlabstats.storage.DeveloperXPData
import com.suenara.gitlabstats.util.StreakCalculator
import java.time.LocalDate

/**
 * Calculates developer XP from user statistics.
 *
 * XP Formula:
 * XP = mrMerged * 100
 *    + locAdded * 0.01
 *    + locDeleted * 0.005
 *    + threadsReceived * (-5)  // penalty
 *    + qualityBonus * 50
 *    + streak * 20
 *    + approves * 15
 *    + threads * 25
 *    + comments * 5
 */
class CalculateDeveloperXP {

    /**
     * Calculate XP from user stats.
     */
    operator fun invoke(stats: GetFullUserStats.UserFullStats): DeveloperXP {
        val breakdown = calculateBreakdown(stats)
        val totalXp = breakdown.total.coerceAtLeast(0)
        val level = XPConfig.levelFromXp(totalXp)
        val developerClass = DeveloperClass.fromLevel(level)
        val xpToNextLevel = XPConfig.xpToNextLevel(totalXp)
        val progressPercent = XPConfig.progressToNextLevel(totalXp)

        return DeveloperXP(
            user = stats.user,
            xp = totalXp,
            level = level,
            developerClass = developerClass,
            xpToNextLevel = xpToNextLevel,
            progressPercent = progressPercent,
            breakdown = breakdown
        )
    }

    /**
     * Calculate XP breakdown from user stats.
     */
    private fun calculateBreakdown(stats: GetFullUserStats.UserFullStats): XPBreakdown {
        // MR merged XP
        val mrMergedXp = stats.mrMerged * XPConfig.XP_PER_MR_MERGED

        // LOC XP (scaled by multiplier)
        val locAddedXp = (stats.locAdded * XPConfig.XP_PER_LOC_ADDED).toLong()
        val locDeletedXp = (stats.locDeleted * XPConfig.XP_PER_LOC_DELETED).toLong()

        // Penalty for threads received (indicates code quality issues)
        val threadsReceivedPenalty = stats.threadsReceivedOnMr * XPConfig.XP_PENALTY_PER_THREAD

        // Quality bonus (based on qualityScore from UserFullStats)
        val qualityBonus = (stats.qualityScore * XPConfig.QUALITY_BONUS_MULTIPLIER / 10).toLong()

        // Streak bonus - anchored on the last date with recorded activity in this stats slice,
        // not on today: a report about a past period must not compute a streak that always
        // reads 0 just because "today" falls outside the period being reported on
        // (plan warm-yawning-kazoo.md, priority 3.3).
        val streakPeriodEnd = stats.dailyActivity.keys.maxOrNull() ?: LocalDate.now()
        val streak = StreakCalculator.calculateCurrentStreak(
            stats.dailyActivity,
            streakPeriodEnd
        )
        val streakBonus = streak * XPConfig.XP_PER_STREAK_DAY

        // Review activity XP
        val approvesXp = stats.approves * XPConfig.XP_PER_APPROVE
        val threadsXp = stats.threads * XPConfig.XP_PER_THREAD
        val commentsXp = stats.comments * XPConfig.XP_PER_COMMENT

        return XPBreakdown(
            mrMerged = mrMergedXp,
            locAdded = locAddedXp,
            locDeleted = locDeletedXp,
            threadsReceived = threadsReceivedPenalty,
            qualityBonus = qualityBonus,
            streakBonus = streakBonus,
            approves = approvesXp,
            threads = threadsXp,
            comments = commentsXp
        )
    }

    /**
     * Convert DeveloperXP to storage entity.
     */
    fun toEntity(xp: DeveloperXP, streak: Int = 0, maxStreak: Int = 0): DeveloperXPData {
        return DeveloperXPData(
            id = xp.user.id,
            userId = xp.user.id,
            username = xp.user.username,
            name = xp.user.name,
            xp = xp.xp,
            level = xp.level,
            lastCalculated = System.currentTimeMillis(),
            mrMergedXp = xp.breakdown.mrMerged,
            locAddedXp = xp.breakdown.locAdded,
            locDeletedXp = xp.breakdown.locDeleted,
            threadsReceivedPenalty = xp.breakdown.threadsReceived,
            qualityBonus = xp.breakdown.qualityBonus,
            streakBonus = xp.breakdown.streakBonus,
            approvesXp = xp.breakdown.approves,
            threadsXp = xp.breakdown.threads,
            commentsXp = xp.breakdown.comments,
            streak = streak,
            maxStreak = maxStreak
        )
    }

    /**
     * Convert storage entity back to DeveloperXP.
     */
    fun fromEntity(entity: DeveloperXPData, user: com.suenara.gitlabstats.model.User): DeveloperXP {
        val breakdown = XPBreakdown(
            mrMerged = entity.mrMergedXp,
            locAdded = entity.locAddedXp,
            locDeleted = entity.locDeletedXp,
            threadsReceived = entity.threadsReceivedPenalty,
            qualityBonus = entity.qualityBonus,
            streakBonus = entity.streakBonus,
            approves = entity.approvesXp,
            threads = entity.threadsXp,
            comments = entity.commentsXp
        )

        return DeveloperXP(
            user = user,
            xp = entity.xp,
            level = entity.level,
            developerClass = DeveloperClass.fromLevel(entity.level),
            xpToNextLevel = XPConfig.xpToNextLevel(entity.xp),
            progressPercent = XPConfig.progressToNextLevel(entity.xp),
            breakdown = breakdown
        )
    }
}
