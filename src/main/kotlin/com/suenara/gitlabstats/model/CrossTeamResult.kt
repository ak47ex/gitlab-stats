package com.suenara.gitlabstats.model

import java.time.Duration
import java.time.LocalDate

/**
 * Team statistics for comparison in cross-team reports.
 */
data class TeamComparisonStats(
    val projectId: Long,
    val projectName: String,
    val totalMrs: Int,
    val totalReviews: Int,
    val totalApproves: Int,
    val totalThreads: Int,
    val totalComments: Int,
    val medianResponseTime: Duration?,
    val qualityScore: Double,
    val topPerformer: User?,
    val topPerformerScore: Double,
    val badgesEarned: Int,
    val avgStreak: Double,
    val activeReviewers: Int
) {
    /**
     * Calculate a weighted score for team comparison.
     */
    val teamScore: Double
        get() = totalReviews * 1.0 + totalApproves * 0.5 + qualityScore * 10 + badgesEarned * 5
}

/**
 * Top performer by category in cross-team aggregation.
 */
data class TopPerformerByCategory(
    val category: String,
    val categoryIcon: String,
    val user: User,
    val teamName: String,
    val value: Double,
    val valueText: String
)

/**
 * Aggregated entry for cross-team leaderboard.
 *
 * Invariant: per-project entries (built by AggregateCrossTeamStats.buildLeaderboardEntry)
 * carry [medianTimeToFirstComment] and [medianSelfResolveTime] as null - both duration
 * medians are filled only during cross-project aggregation in aggregateLeaderboard,
 * from the pooled raw values of the user's projects.
 */
data class CrossTeamLeaderboardEntry(
    val position: Int,
    val user: User,
    val teamName: String,
    val projectId: Long,
    val engagementScore: Double,
    val approves: Int,
    val threads: Int,
    val comments: Int,
    val mrCoverage: Double,
    val authorDiversity: Double,
    val reviewQuality: Double,
    val medianTimeToFirstComment: Duration?,
    val medianSelfResolveTime: Duration?,
    val streak: Int,
    val badges: List<BadgeWithLevel>
)

/**
 * Complete cross-team aggregation result.
 */
data class CrossTeamResult(
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val aggregatedLeaderboard: List<CrossTeamLeaderboardEntry>,
    val teamComparison: List<TeamComparisonStats>,
    val topPerformers: List<TopPerformerByCategory>,
    val totalMrCount: Int,
    val totalReviewers: Int,
    val projectNames: Map<Long, String>
) {
    /**
     * Get team name by project ID.
     */
    fun getTeamName(projectId: Long): String = projectNames[projectId] ?: "Unknown Team"
}
