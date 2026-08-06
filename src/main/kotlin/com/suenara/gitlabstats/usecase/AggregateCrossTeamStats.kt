package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.*
import com.suenara.gitlabstats.repository.discussion.DiscussionRepository
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.StreakCalculator
import com.suenara.gitlabstats.util.concurrentMapWithProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Aggregates review statistics across multiple projects for cross-team comparison.
 */
class AggregateCrossTeamStats(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
    private val discussionRepository: DiscussionRepository,
    private val mrFilter: MrFilter = DefaultMrFilter(),
    private val userFilter: UserFilter = BotUserFilter()
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME

    /**
     * Aggregate statistics from multiple projects.
     */
    suspend operator fun invoke(
        projects: List<Pair<Long, String>>,  // projectId -> displayName
        fromDate: String?,
        toDate: String?,
        excludeUsers: Set<String> = emptySet(),
        includeUsers: Set<String>? = null
    ): CrossTeamResult {
        L.info("Aggregating cross-team stats for ${projects.size} projects...")

        val periodStart = fromDate?.let { LocalDate.parse(it) } ?: LocalDate.now().minusMonths(1)
        val periodEnd = toDate?.let { LocalDate.parse(it) } ?: LocalDate.now()

        val projectNames = projects.associate { it.first to it.second }

        // Collect stats from each project in parallel
        val projectStats = projects.map { (projectId, projectName) ->
            projectId to collectProjectStats(projectId, projectName, periodStart, periodEnd, excludeUsers, includeUsers)
        }.toMap()

        // Aggregate into cross-team leaderboard
        val aggregatedLeaderboard = aggregateLeaderboard(projectStats, periodEnd)

        // Build team comparison
        val teamComparison = buildTeamComparison(projectStats)

        // Find top performers by category
        val topPerformers = findTopPerformers(aggregatedLeaderboard, projectNames)

        // Calculate totals
        val totalMrCount = projectStats.values.sumOf { it.totalMrCount }
        val totalReviewers = aggregatedLeaderboard.size

        return CrossTeamResult(
            periodStart = periodStart,
            periodEnd = periodEnd,
            aggregatedLeaderboard = aggregatedLeaderboard,
            teamComparison = teamComparison,
            topPerformers = topPerformers,
            totalMrCount = totalMrCount,
            totalReviewers = totalReviewers,
            projectNames = projectNames
        )
    }

    private suspend fun collectProjectStats(
        projectId: Long,
        projectName: String,
        periodStart: LocalDate,
        periodEnd: LocalDate,
        excludeUsers: Set<String>,
        includeUsers: Set<String>?
    ): ProjectStatsResult {
        L.info("Collecting stats for $projectName (project $projectId)...")

        val effectiveFilter = when {
            includeUsers != null && includeUsers.isNotEmpty() -> {
                val filters = mutableListOf<UserFilter>(WhitelistUserFilter(includeUsers))
                filters.add(userFilter)
                if (excludeUsers.isNotEmpty()) {
                    filters.add(BotUserFilter(excludeUsers))
                }
                CompositeUserFilter(filters)
            }
            excludeUsers.isNotEmpty() -> {
                CompositeUserFilter(listOf(userFilter, BotUserFilter(excludeUsers)))
            }
            else -> {
                userFilter
            }
        }

        // Fetch MRs
        val query = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = periodStart.toString(),
            createdBefore = periodEnd.toString()
        )
        val allMergeRequests = mergeRequestRepository.getAll(projectId, query)

        // Filter MRs
        val mergeRequests = allMergeRequests.filterNot { mr ->
            (mr.state == MergeRequest.State.MERGED && mrFilter.shouldExclude(mr)) ||
            effectiveFilter.shouldExclude(mr.author)
        }

        val authorIds = mergeRequests.map { it.author.id }.toSet()

        // Process MRs
        val results = mergeRequests.asFlow()
            .concurrentMapWithProgress(concurrency = 4, total = mergeRequests.size, logInterval = 50) { mr ->
                processMergeRequest(projectId, mr)
            }
            .toList()

        // Aggregate by reviewer
        val reviewerStats = mutableMapOf<Long, ReviewerStatsBuilder>()

        results.forEach { result ->
            val mr = mergeRequests.find { it.iid == result.mrIid } ?: return@forEach

            // Process discussions
            result.discussions.forEach { discussion ->
                if (discussion.individualNote) {
                    discussion.notes.forEach { note ->
                        if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                            val builder = reviewerStats.getOrPut(note.author.id) {
                                ReviewerStatsBuilder(note.author.id)
                            }
                            val noteDate = parseDate(note.createdAt)
                            if (noteDate != null) {
                                builder.comments++
                                builder.mrIdsWithActivity.add(result.mrIid)
                                builder.authorIdsReviewed.add(result.authorId)
                                if (note.body.length >= 150) builder.detailedComments++
                                builder.dailyActivity[noteDate] =
                                    builder.dailyActivity.getOrDefault(noteDate, 0) + 1
                            }
                        }
                    }
                } else {
                    val firstNote = discussion.notes.firstOrNull() ?: return@forEach
                    if (!firstNote.system && !effectiveFilter.shouldExclude(firstNote.author)) {
                        val threadAuthorId = firstNote.author.id
                        val builder = reviewerStats.getOrPut(threadAuthorId) {
                            ReviewerStatsBuilder(threadAuthorId)
                        }

                        val threadDate = parseDate(firstNote.createdAt)
                        if (threadDate != null) {
                            builder.threads++
                            builder.mrIdsWithActivity.add(result.mrIid)
                            builder.authorIdsReviewed.add(result.authorId)

                            val timeToComment = Duration.between(
                                result.mrCreatedAt,
                                parseDateTime(firstNote.createdAt)
                            )
                            if (!timeToComment.isNegative) {
                                builder.firstCommentTimes.add(timeToComment)
                            }
                        }
                    }

                    // Count all notes as comments
                    discussion.notes.forEach { note ->
                        if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                            val noteBuilder = reviewerStats.getOrPut(note.author.id) {
                                ReviewerStatsBuilder(note.author.id)
                            }
                            val noteDate = parseDate(note.createdAt)
                            if (noteDate != null) {
                                noteBuilder.comments++
                                noteBuilder.mrIdsWithActivity.add(result.mrIid)
                                noteBuilder.authorIdsReviewed.add(result.authorId)
                                noteBuilder.dailyActivity[noteDate] =
                                    noteBuilder.dailyActivity.getOrDefault(noteDate, 0) + 1
                            }
                        }
                    }
                }
            }

            // Process approvals
            result.approvalStatus?.approvedBy?.forEach { approver ->
                if (!effectiveFilter.shouldExclude(approver)) {
                    val builder = reviewerStats.getOrPut(approver.id) {
                        ReviewerStatsBuilder(approver.id)
                    }
                    builder.approves++
                    builder.mrIdsWithActivity.add(result.mrIid)
                    builder.authorIdsReviewed.add(result.authorId)
                }
            }
        }

        // Build leaderboard entries
        val totalMrCount = mergeRequests.size
        val totalAuthorCount = authorIds.size

        val entries = reviewerStats.map { (userId, builder) ->
            val user = try {
                userRepository.getUser(userId)
            } catch (e: Exception) {
                User(id = userId, username = "unknown", name = "Unknown", state = "active", avatarUrl = "", webUrl = "")
            }
            buildLeaderboardEntry(user, builder, totalMrCount, totalAuthorCount, periodEnd, projectId, projectName)
            // Username breaks ties so equal scores stay in a stable order (td-010).
        }.sortedWith(compareByDescending<CrossTeamLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })

        return ProjectStatsResult(
            projectId = projectId,
            projectName = projectName,
            entries = entries,
            totalMrCount = totalMrCount,
            totalAuthorCount = totalAuthorCount
        )
    }

    private data class ProjectStatsResult(
        val projectId: Long,
        val projectName: String,
        val entries: List<CrossTeamLeaderboardEntry>,
        val totalMrCount: Int,
        val totalAuthorCount: Int
    )

    private suspend fun processMergeRequest(
        projectId: Long,
        mr: MergeRequest
    ): MrProcessingResult = coroutineScope {
        val discussionsDeferred = async {
            runCatching { discussionRepository.getMrDiscussions(projectId, mr.iid, mr.state.name.lowercase()) }.getOrNull() ?: emptyList()
        }
        val approvalsDeferred = async {
            runCatching { mergeRequestRepository.getApprovalStatus(projectId, mr.iid, mr.state.name.lowercase()) }.getOrNull()
        }

        val mrCreatedAt = parseDateTime(mr.createdAt) ?: LocalDateTime.now()

        MrProcessingResult(
            mrIid = mr.iid,
            authorId = mr.author.id,
            mrCreatedAt = mrCreatedAt,
            discussions = discussionsDeferred.await(),
            approvalStatus = approvalsDeferred.await()
        )
    }

    private data class MrProcessingResult(
        val mrIid: Long,
        val authorId: Long,
        val mrCreatedAt: LocalDateTime,
        val discussions: List<Discussion>,
        val approvalStatus: ApprovalStatus?
    )

    private fun buildLeaderboardEntry(
        user: User,
        builder: ReviewerStatsBuilder,
        totalMrCount: Int,
        totalAuthorCount: Int,
        periodEnd: LocalDate,
        projectId: Long,
        projectName: String
    ): CrossTeamLeaderboardEntry {
        val engagementScore = builder.approves * 1.0 + builder.threads * 3.0 + builder.comments * 1.0
        val mrCoverage = if (totalMrCount > 0) {
            builder.mrIdsWithActivity.size.toDouble() / totalMrCount * 100.0
        } else 0.0
        val authorDiversity = if (totalAuthorCount > 0) {
            builder.authorIdsReviewed.size.toDouble() / totalAuthorCount * 100.0
        } else 0.0
        val reviewQuality = if (builder.approves > 0) {
            builder.threads.toDouble() / builder.approves
        } else 0.0
        val avgTimeToFirstComment = if (builder.firstCommentTimes.isNotEmpty()) {
            Duration.ofMillis(builder.firstCommentTimes.map { it.toMillis() }.average().toLong())
        } else null

        val streak = StreakCalculator.calculateCurrentStreak(builder.dailyActivity, periodEnd)

        // Assign key badges
        val badges = mutableListOf<BadgeWithLevel>()

        Badge.findLevel(Badge.QUALITY_GUARDIAN, reviewQuality)?.let {
            badges.add(BadgeWithLevel(Badge.QUALITY_GUARDIAN, it, reviewQuality))
        }
        Badge.findLevel(Badge.MR_HUNTER, mrCoverage)?.let {
            badges.add(BadgeWithLevel(Badge.MR_HUNTER, it, mrCoverage))
        }
        Badge.findLevel(Badge.TEAM_PLAYER, authorDiversity)?.let {
            badges.add(BadgeWithLevel(Badge.TEAM_PLAYER, it, authorDiversity))
        }
        Badge.findLevel(Badge.STREAK_MASTER, streak.toDouble())?.let {
            badges.add(BadgeWithLevel(Badge.STREAK_MASTER, it, streak.toDouble()))
        }
        Badge.findLevel(Badge.ENGAGEMENT_CHAMPION, engagementScore)?.let {
            badges.add(BadgeWithLevel(Badge.ENGAGEMENT_CHAMPION, it, engagementScore))
        }

        return CrossTeamLeaderboardEntry(
            position = 0,
            user = user,
            teamName = projectName,
            projectId = projectId,
            engagementScore = engagementScore,
            approves = builder.approves,
            threads = builder.threads,
            comments = builder.comments,
            mrCoverage = mrCoverage,
            authorDiversity = authorDiversity,
            reviewQuality = reviewQuality,
            avgTimeToFirstComment = avgTimeToFirstComment,
            streak = streak,
            badges = badges.sortedByDescending { it.level.level }
        )
    }

    private fun aggregateLeaderboard(
        projectStats: Map<Long, ProjectStatsResult>,
        periodEnd: LocalDate
    ): List<CrossTeamLeaderboardEntry> {
        // Merge entries by user (same user might appear in multiple projects)
        val userEntries = mutableMapOf<Long, MutableList<CrossTeamLeaderboardEntry>>()

        projectStats.values.forEach { stats ->
            stats.entries.forEach { entry ->
                userEntries.getOrPut(entry.user.id) { mutableListOf() }.add(entry)
            }
        }

        // Aggregate per user
        val aggregated = userEntries.map { (userId, entries) ->
            if (entries.size == 1) {
                entries.first()
            } else {
                // Merge stats from multiple projects
                val combined = entries.reduce { acc, entry ->
                    CrossTeamLeaderboardEntry(
                        position = 0,
                        user = acc.user,
                        teamName = "Multiple Teams",
                        projectId = 0,
                        engagementScore = acc.engagementScore + entry.engagementScore,
                        approves = acc.approves + entry.approves,
                        threads = acc.threads + entry.threads,
                        comments = acc.comments + entry.comments,
                        mrCoverage = (acc.mrCoverage + entry.mrCoverage) / 2,
                        authorDiversity = (acc.authorDiversity + entry.authorDiversity) / 2,
                        reviewQuality = (acc.reviewQuality + entry.reviewQuality) / 2,
                        avgTimeToFirstComment = if (acc.avgTimeToFirstComment != null && entry.avgTimeToFirstComment != null) {
                            Duration.ofMillis((acc.avgTimeToFirstComment.toMillis() + entry.avgTimeToFirstComment.toMillis()) / 2)
                        } else acc.avgTimeToFirstComment ?: entry.avgTimeToFirstComment,
                        streak = maxOf(acc.streak, entry.streak),
                        badges = (acc.badges + entry.badges).distinctBy { it.badge.id }.sortedByDescending { it.level.level }
                    )
                }
                combined
            }
            // Username breaks ties so equal scores stay in a stable order (td-010).
        }.sortedWith(compareByDescending<CrossTeamLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })

        // Assign positions
        return aggregated.mapIndexed { index, entry -> entry.copy(position = index + 1) }
    }

    private fun buildTeamComparison(projectStats: Map<Long, ProjectStatsResult>): List<TeamComparisonStats> {
        return projectStats.values.map { stats ->
            val topEntry = stats.entries.firstOrNull()
            val avgResponseTime = stats.entries
                .mapNotNull { it.avgTimeToFirstComment }
                .takeIf { it.isNotEmpty() }
                ?.let { Duration.ofMillis(it.map { d -> d.toMillis() }.average().toLong()) }

            val avgQuality = stats.entries
                .filter { it.reviewQuality > 0 }
                .takeIf { it.isNotEmpty() }
                ?.map { it.reviewQuality }
                ?.average() ?: 0.0

            val avgStreak = stats.entries
                .takeIf { it.isNotEmpty() }
                ?.map { it.streak.toDouble() }
                ?.average() ?: 0.0

            val totalReviews = stats.entries.sumOf { it.approves + it.threads + it.comments }
            val badgesEarned = stats.entries.sumOf { it.badges.size }

            TeamComparisonStats(
                projectId = stats.projectId,
                projectName = stats.projectName,
                totalMrs = stats.totalMrCount,
                totalReviews = totalReviews,
                totalApproves = stats.entries.sumOf { it.approves },
                totalThreads = stats.entries.sumOf { it.threads },
                totalComments = stats.entries.sumOf { it.comments },
                avgResponseTime = avgResponseTime,
                qualityScore = avgQuality * 20, // Convert to 0-100 scale
                topPerformer = topEntry?.user,
                topPerformerScore = topEntry?.engagementScore ?: 0.0,
                badgesEarned = badgesEarned,
                avgStreak = avgStreak,
                activeReviewers = stats.entries.size
            )
            // Team name breaks ties so equal scores stay in a stable order (td-010).
        }.sortedWith(compareByDescending<TeamComparisonStats> { it.teamScore }.thenBy { it.projectName })
    }

    private fun findTopPerformers(
        leaderboard: List<CrossTeamLeaderboardEntry>,
        projectNames: Map<Long, String>
    ): List<TopPerformerByCategory> {
        if (leaderboard.isEmpty()) return emptyList()

        val result = mutableListOf<TopPerformerByCategory>()

        // Most Active (by engagement score)
        leaderboard.maxByOrNull { it.engagementScore }?.let { entry ->
            result.add(TopPerformerByCategory(
                category = "Самый активный",
                categoryIcon = "🔥",
                user = entry.user,
                teamName = projectNames[entry.projectId] ?: entry.teamName,
                value = entry.engagementScore,
                valueText = "${entry.engagementScore.toInt()} очков"
            ))
        }

        // Fastest (by avg response time)
        leaderboard
            .filter { it.avgTimeToFirstComment != null }
            .minByOrNull { it.avgTimeToFirstComment!!.toMillis() }
            ?.let { entry ->
                val avgTime = entry.avgTimeToFirstComment!!
                result.add(TopPerformerByCategory(
                    category = "Самый быстрый",
                    categoryIcon = "⚡",
                    user = entry.user,
                    teamName = projectNames[entry.projectId] ?: entry.teamName,
                    value = avgTime.toMinutes().toDouble(),
                    valueText = formatDuration(avgTime)
                ))
            }

        // Best Quality (by review quality)
        leaderboard
            .filter { it.reviewQuality > 0 && it.approves > 0 }
            .maxByOrNull { it.reviewQuality }
            ?.let { entry ->
                result.add(TopPerformerByCategory(
                    category = "Лучшее качество",
                    categoryIcon = "🛡️",
                    user = entry.user,
                    teamName = projectNames[entry.projectId] ?: entry.teamName,
                    value = entry.reviewQuality,
                    valueText = String.format("%.1f тредов/аппрув", entry.reviewQuality)
                ))
            }

        // Most Helpful (by author diversity)
        leaderboard.maxByOrNull { it.authorDiversity }?.let { entry ->
            result.add(TopPerformerByCategory(
                category = "Самый отзывчивый",
                categoryIcon = "🤝",
                user = entry.user,
                teamName = projectNames[entry.projectId] ?: entry.teamName,
                value = entry.authorDiversity,
                valueText = String.format("%.0f%% авторов", entry.authorDiversity)
            ))
        }

        return result
    }

    private class ReviewerStatsBuilder(val userId: Long) {
        var approves: Int = 0
        var threads: Int = 0
        var comments: Int = 0
        var detailedComments: Int = 0
        val mrIdsWithActivity: MutableSet<Long> = mutableSetOf()
        val authorIdsReviewed: MutableSet<Long> = mutableSetOf()
        val dailyActivity: MutableMap<LocalDate, Int> = mutableMapOf()
        val firstCommentTimes: MutableList<Duration> = mutableListOf()
    }

    private fun parseDate(dateTimeStr: String): LocalDate? =
        try { parseDateTime(dateTimeStr)?.toLocalDate() } catch (e: Exception) { null }

    private fun parseDateTime(dateTimeStr: String): LocalDateTime? =
        try { LocalDateTime.parse(dateTimeStr, isoFormatter) } catch (e: Exception) { null }

    private fun formatDuration(duration: Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
    }
}
