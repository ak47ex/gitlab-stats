package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.TeamAchievement
import com.suenara.gitlabstats.model.TeamAchievementStatus
import com.suenara.gitlabstats.model.TeamAchievementsResult
import com.suenara.gitlabstats.model.TeamStatsForAchievements
import com.suenara.gitlabstats.util.StreakCalculator
import java.time.LocalDate

/**
 * Calculates team achievements based on collective statistics.
 */
class CalculateTeamAchievements {

    /**
     * Calculate team achievements from user statistics.
     */
    operator fun invoke(userStats: Collection<GetFullUserStats.UserFullStats>): TeamAchievementsResult {
        val teamStats = calculateTeamStats(userStats)
        val achievements = calculateAchievements(teamStats, userStats)
        val achievedCount = achievements.count { it.achieved }
        val teamLevel = calculateTeamLevel(achievements, teamStats)

        return TeamAchievementsResult(
            achievements = achievements,
            teamStats = teamStats,
            achievedCount = achievedCount,
            teamLevel = teamLevel
        )
    }

    /**
     * Calculate aggregated team statistics.
     */
    private fun calculateTeamStats(userStats: Collection<GetFullUserStats.UserFullStats>): TeamStatsForAchievements {
        val statsList = userStats.toList()

        // MR lifetime (average across users with merged MRs)
        val avgMrLifetimeHours = statsList
            .filter { it.avgMrLifetimeHours > 0 }
            .map { it.avgMrLifetimeHours }
            .average().let { if (it.isNaN()) 0.0 else it }

        // MR counts
        val totalMrs = statsList.sumOf { it.mrTotal }.toInt()
        val mergedMrs = statsList.sumOf { it.mrMerged }.toInt()

        // Review coverage (approximation: users with approves / active users)
        val activeUsers = statsList.filter { it.mrTotal > 0 || it.threads > 0 || it.approves > 0 }
        val usersWithReview = statsList.filter { it.threads > 0 || it.approves > 0 }
        val mrReviewCoverage = if (activeUsers.isNotEmpty()) {
            usersWithReview.size.toDouble() / activeUsers.size * 100
        } else 0.0

        // High thread MRs (approximation based on total threads received)
        val totalThreadsReceived = statsList.sumOf { it.threadsReceivedOnMr }
        val mrsWithHighThreads = (totalThreadsReceived / 20.0).toInt() // Approximation

        // Quality score average
        val avgQualityScore = statsList.map { it.qualityScore }.average().let { if (it.isNaN()) 0.0 else it }

        // LOC and activity totals
        val totalLoc = statsList.sumOf { it.locTotal }
        val totalApproves = statsList.sumOf { it.approves }
        val totalThreads = statsList.sumOf { it.threads }

        // Member activity
        val totalMemberCount = statsList.size
        val activeMemberCount = statsList.count { it.mrTotal > 0 || it.threads > 0 || it.approves > 0 }

        // Streaks - anchored on each member's own last active date, not today, so a report
        // about a past period does not read everyone's streak as broken (same fix as
        // CalculateDeveloperXP.kt and CalculateQuests.kt, plan warm-yawning-kazoo.md, 3.3).
        val streaks = statsList.map {
            val periodEnd = it.dailyActivity.keys.maxOrNull() ?: LocalDate.now()
            StreakCalculator.calculateCurrentStreak(it.dailyActivity, periodEnd)
        }
        val minStreak = streaks.minOrNull() ?: 0
        val avgStreak = streaks.average().let { if (it.isNaN()) 0.0 else it }

        return TeamStatsForAchievements(
            avgMrLifetimeHours = avgMrLifetimeHours,
            totalMrs = totalMrs,
            mergedMrs = mergedMrs,
            mrWithReviewCount = usersWithReview.size,
            mrReviewCoverage = mrReviewCoverage,
            mrsWithHighThreads = mrsWithHighThreads,
            avgQualityScore = avgQualityScore,
            totalLoc = totalLoc,
            totalApproves = totalApproves,
            totalThreads = totalThreads,
            activeMemberCount = activeMemberCount,
            totalMemberCount = totalMemberCount,
            minStreak = minStreak,
            avgStreak = avgStreak
        )
    }

    /**
     * Calculate each team achievement.
     */
    private fun calculateAchievements(
        teamStats: TeamStatsForAchievements,
        userStats: Collection<GetFullUserStats.UserFullStats>
    ): List<TeamAchievementStatus> {
        return TeamAchievement.entries.map { achievement ->
            calculateAchievement(achievement, teamStats, userStats)
        }
    }

    /**
     * Calculate a single achievement.
     */
    private fun calculateAchievement(
        achievement: TeamAchievement,
        teamStats: TeamStatsForAchievements,
        userStats: Collection<GetFullUserStats.UserFullStats>
    ): TeamAchievementStatus {
        return when (achievement) {
            TeamAchievement.WELL_OILED_MACHINE -> {
                val achieved = teamStats.avgMrLifetimeHours in 0.1..8.0
                val progress = if (teamStats.avgMrLifetimeHours > 0) {
                    (8.0 - teamStats.avgMrLifetimeHours).coerceIn(0.0, 8.0) / 8.0
                } else 0.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress,
                    progressText = "Среднее время: ${String.format("%.1f", teamStats.avgMrLifetimeHours)}ч",
                    value = teamStats.avgMrLifetimeHours
                )
            }

            TeamAchievement.CODE_REVIEW_NINJAS -> {
                val achieved = teamStats.mrReviewCoverage >= 100.0
                val progress = teamStats.mrReviewCoverage / 100.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress,
                    progressText = "Покрытие ревью: ${String.format("%.1f", teamStats.mrReviewCoverage)}%",
                    value = teamStats.mrReviewCoverage
                )
            }

            TeamAchievement.QUALITY_GATE -> {
                val achieved = teamStats.mrsWithHighThreads == 0 && teamStats.mergedMrs > 0
                val progress = if (teamStats.mergedMrs > 0) {
                    1.0 - (teamStats.mrsWithHighThreads.toDouble() / teamStats.mergedMrs).coerceIn(0.0, 1.0)
                } else 0.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress,
                    progressText = "MR с >20 тредами: ${teamStats.mrsWithHighThreads}",
                    value = teamStats.mrsWithHighThreads.toDouble()
                )
            }

            TeamAchievement.SPRINT_HEROES -> {
                val achieved = teamStats.avgMrLifetimeHours in 0.1..24.0
                val progress = if (teamStats.avgMrLifetimeHours > 0) {
                    (24.0 - teamStats.avgMrLifetimeHours).coerceIn(0.0, 24.0) / 24.0
                } else 0.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress,
                    progressText = "Среднее время: ${String.format("%.1f", teamStats.avgMrLifetimeHours)}ч",
                    value = teamStats.avgMrLifetimeHours
                )
            }

            TeamAchievement.HIGH_VELOCITY -> {
                val achieved = teamStats.mergedMrs >= 20
                val progress = teamStats.mergedMrs.toDouble() / 20.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Вмёржено MR: ${teamStats.mergedMrs}/20",
                    value = teamStats.mergedMrs.toDouble()
                )
            }

            TeamAchievement.ZERO_BUG_POLICY -> {
                val achieved = teamStats.avgQualityScore >= 90.0
                val progress = teamStats.avgQualityScore / 90.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Средний quality: ${String.format("%.1f", teamStats.avgQualityScore)}%",
                    value = teamStats.avgQualityScore
                )
            }

            TeamAchievement.COLLABORATION_KINGS -> {
                // Check if each user with MRs received threads from multiple people
                val avgReviewersPerMr = if (teamStats.mergedMrs > 0) {
                    userStats.sumOf { it.threadsReceivedOnMr + it.approves }.toDouble() / teamStats.mergedMrs
                } else 0.0
                val achieved = avgReviewersPerMr >= 3.0
                val progress = avgReviewersPerMr / 3.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Среднее ревьюверов: ${String.format("%.1f", avgReviewersPerMr)}",
                    value = avgReviewersPerMr
                )
            }

            TeamAchievement.ACTIVE_TEAM -> {
                val achieved = teamStats.minStreak >= 1 && teamStats.activeMemberCount == teamStats.totalMemberCount
                val progress = if (teamStats.totalMemberCount > 0) {
                    teamStats.activeMemberCount.toDouble() / teamStats.totalMemberCount
                } else 0.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress,
                    progressText = "Активных: ${teamStats.activeMemberCount}/${teamStats.totalMemberCount}",
                    value = progress * 100
                )
            }

            TeamAchievement.CODE_WIZARDS -> {
                val achieved = teamStats.totalLoc >= 50000
                val progress = teamStats.totalLoc.toDouble() / 50000.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Всего LOC: ${teamStats.totalLoc}/50000",
                    value = teamStats.totalLoc.toDouble()
                )
            }

            TeamAchievement.REVIEW_CHAMPIONS -> {
                val achieved = teamStats.totalApproves >= 500
                val progress = teamStats.totalApproves.toDouble() / 500.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Всего аппрувов: ${teamStats.totalApproves}/500",
                    value = teamStats.totalApproves.toDouble()
                )
            }

            TeamAchievement.THOUSAND_EYES -> {
                val achieved = teamStats.totalThreads >= 200
                val progress = teamStats.totalThreads.toDouble() / 200.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Всего тредов: ${teamStats.totalThreads}/200",
                    value = teamStats.totalThreads.toDouble()
                )
            }

            TeamAchievement.UNSTOPPABLE_SQUAD -> {
                val achieved = teamStats.avgStreak >= 3.0
                val progress = teamStats.avgStreak / 3.0
                TeamAchievementStatus(
                    achievement = achievement,
                    achieved = achieved,
                    progress = progress.coerceAtMost(1.0),
                    progressText = "Средний streak: ${String.format("%.1f", teamStats.avgStreak)}/3 дней",
                    value = teamStats.avgStreak
                )
            }
        }
    }

    /**
     * Calculate team level based on achievements.
     */
    private fun calculateTeamLevel(
        achievements: List<TeamAchievementStatus>,
        teamStats: TeamStatsForAchievements
    ): Int {
        val achievementPoints = achievements.count { it.achieved } * 10
        val qualityPoints = (teamStats.avgQualityScore / 10).toInt()
        val activityPoints = (teamStats.avgStreak / 5).toInt()

        return achievementPoints + qualityPoints + activityPoints
    }

    /**
     * Get achievement ranking (which teams achieved this).
     */
    fun getAchievementRanking(
        allResults: Map<String, TeamAchievementsResult>,
        achievementId: String
    ): List<Pair<String, TeamAchievementStatus>> {
        return allResults.map { (teamName, result) ->
            val status = result.achievements.find { it.achievement.id == achievementId }
            teamName to (status ?: return@map null)
        }.filterNotNull()
            .sortedByDescending { it.second.value }
    }
}
