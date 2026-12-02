package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.*
import com.suenara.gitlabstats.repository.discussion.DiscussionRepository
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.GitLabTime
import com.suenara.gitlabstats.util.StreakCalculator
import com.suenara.gitlabstats.util.concurrentMapWithProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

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

        // Aggregate by reviewer. Declared before the collection so the collector mutates
        // one map across all MRs; created inside the lambda it would be reset on every
        // result and the cross-team stats would come out empty.
        val reviewerStats = mutableMapOf<Long, ReviewerStatsBuilder>()

        // Results come from these very MRs, so the check is purely defensive - but it
        // must not be a find-per-result (O(n^2)); a set gives O(1) and no unused local
        // (same shape as GetReviewLeaderboard).
        val mergeRequestIids = mergeRequests.mapTo(mutableSetOf()) { it.iid }

        // Process MRs and aggregate each result on arrival instead of materialising the
        // whole list first: only the in-flight MRs and a small channel buffer are
        // retained, not every result of the period.
        mergeRequests.asFlow()
            .concurrentMapWithProgress(concurrency = 4, total = mergeRequests.size, logInterval = 50) { mr ->
                processMergeRequest(projectId, mr)
            }
            .collect { result ->
                if (result.mrIid !in mergeRequestIids) return@collect

                // Process discussions
                result.discussions.forEach { discussion ->
                    if (discussion.individualNote) {
                        discussion.notes.forEach { note ->
                            if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                                val noteDateTime = GitLabTime.parseDateTime(note.createdAt)
                                val noteDate = noteDateTime?.toLocalDate()
                                // The whole note-processing block is gated by the note date,
                                // symmetrically to GetReviewLeaderboard: a retro report
                                // (to_date in the past) must not pick up notes written after
                                // to_date on MRs of the period, neither into the activity
                                // counters nor into the timing metric. The builder is created
                                // only after the gate passes - an author whose every note is
                                // out of the window must not get a zero-score entry.
                                if (noteDate != null && isInDateRange(noteDate, periodStart, periodEnd)) {
                                    val builder = reviewerStats.getOrPut(note.author.id) {
                                        ReviewerStatsBuilder(note.author.id)
                                    }
                                    builder.comments++
                                    builder.mrIdsWithActivity.add(result.mrIid)
                                    builder.authorIdsReviewed.add(result.authorId)
                                    if (note.body.length >= 150) builder.detailedComments++
                                    builder.dailyActivity[noteDate] =
                                        builder.dailyActivity.getOrDefault(noteDate, 0) + 1
                                    ReviewerMetrics.offerFirstComment(builder.firstComments, result.mrIid, result.mrCreatedAt, noteDateTime)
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

                            // Dated by the resolve (not the thread creation), filtered to the
                            // reporting period; see ReviewerMetrics.selfResolveDelay.
                            ReviewerMetrics.selfResolveDelay(discussion)?.let { fact ->
                                if (isInDateRange(fact.date, periodStart, periodEnd)) {
                                    builder.datedSelfResolveDelays.add(fact)
                                }
                            }

                            val threadDate = GitLabTime.parseDate(firstNote.createdAt)
                            if (threadDate != null && isInDateRange(threadDate, periodStart, periodEnd)) {
                                builder.threads++
                                builder.mrIdsWithActivity.add(result.mrIid)
                                builder.authorIdsReviewed.add(result.authorId)
                            }
                        }

                        // Count all notes as comments
                        discussion.notes.forEach { note ->
                            if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                                val noteDateTime = GitLabTime.parseDateTime(note.createdAt)
                                val noteDate = noteDateTime?.toLocalDate()
                                // Offered to EVERY note author (replies in foreign threads
                                // included), each note gated by ITS OWN date. Unlike
                                // GetReviewLeaderboard, this loop sits OUTSIDE the
                                // threadDate gate above (pre-existing arrangement, see
                                // td-029): a reply in a thread created outside the window
                                // still counts when the reply's own date is inside it.
                                // The builder is created only after the gate passes.
                                if (noteDate != null && isInDateRange(noteDate, periodStart, periodEnd)) {
                                    val noteBuilder = reviewerStats.getOrPut(note.author.id) {
                                        ReviewerStatsBuilder(note.author.id)
                                    }
                                    noteBuilder.comments++
                                    noteBuilder.mrIdsWithActivity.add(result.mrIid)
                                    noteBuilder.authorIdsReviewed.add(result.authorId)
                                    noteBuilder.dailyActivity[noteDate] =
                                        noteBuilder.dailyActivity.getOrDefault(noteDate, 0) + 1
                                    ReviewerMetrics.offerFirstComment(noteBuilder.firstComments, result.mrIid, result.mrCreatedAt, noteDateTime)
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

        // Builders whose every activity fell outside the reporting window must not
        // become zero-score entries (and must not trigger a userRepository lookup per
        // author). A builder with only dated data (e.g. self-resolve delays landed in
        // the window while the thread's counters did not) is legitimate - keep it.
        val activeStats = reviewerStats.filterValues {
            it.comments > 0 || it.threads > 0 || it.approves > 0 ||
                !it.firstComments.isEmpty || it.datedSelfResolveDelays.isNotEmpty()
        }

        val entries = activeStats.map { (userId, builder) ->
            val user = try {
                userRepository.getUser(userId)
            } catch (e: Exception) {
                User(id = userId, username = "unknown", name = "Unknown", state = "active", avatarUrl = "", webUrl = "")
            }
            buildLeaderboardEntry(user, builder, totalMrCount, totalAuthorCount, periodEnd, projectId, projectName)
            // Username breaks ties so equal scores stay in a stable order.
        }.sortedWith(compareByDescending<CrossTeamLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })

        return ProjectStatsResult(
            projectId = projectId,
            projectName = projectName,
            entries = entries,
            // Raw dated values per reviewer: pooled across projects before aggregation,
            // so cross-project medians are computed over concatenated raw data.
            rawMetrics = activeStats.mapValues { (_, builder) ->
                ReviewerRawMetrics(
                    datedFirstComments = builder.firstComments.toList(),
                    datedSelfResolveDelays = builder.datedSelfResolveDelays.toList()
                )
            },
            totalMrCount = totalMrCount,
            totalAuthorCount = totalAuthorCount
        )
    }

    private data class ProjectStatsResult(
        val projectId: Long,
        val projectName: String,
        val entries: List<CrossTeamLeaderboardEntry>,
        val rawMetrics: Map<Long, ReviewerRawMetrics>,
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

        val mrCreatedAt = GitLabTime.parseDateTime(mr.createdAt) ?: LocalDateTime.now()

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
        // Duration metrics are NOT computed here: aggregateLeaderboard always recomputes
        // them from the pooled raw values (per-project medians of multi-project users
        // would be computed twice and thrown away).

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
            // Overwritten by aggregateLeaderboard from the pooled raw values.
            medianTimeToFirstComment = null,
            medianSelfResolveTime = null,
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
        val userRawMetrics = mutableMapOf<Long, MutableList<ReviewerRawMetrics>>()

        projectStats.values.forEach { stats ->
            stats.entries.forEach { entry ->
                userEntries.getOrPut(entry.user.id) { mutableListOf() }.add(entry)
            }
            stats.rawMetrics.forEach { (userId, raw) ->
                userRawMetrics.getOrPut(userId) { mutableListOf() }.add(raw)
            }
        }

        // Aggregate per user
        val aggregated = userEntries.map { (userId, entries) ->
            val base = if (entries.size == 1) {
                entries.first()
            } else {
                // Merge stats from multiple projects. The duration metrics are passed as
                // null here on purpose: they are recomputed right below from the pooled
                // raw values regardless, so any acc-derived value would be misleading.
                entries.reduce { acc, entry ->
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
                        medianTimeToFirstComment = null,
                        medianSelfResolveTime = null,
                        streak = maxOf(acc.streak, entry.streak),
                        badges = (acc.badges + entry.badges).distinctBy { it.badge.id }.sortedByDescending { it.level.level }
                    )
                }
            }
            // Duration metrics come from the CONCATENATED raw values of the user's
            // projects (single-project users included - one raw list), not averaged from
            // per-project medians: a "median of medians" would misrepresent users whose
            // projects differ in MR volume.
            val raw = userRawMetrics[userId].orEmpty()
            base.copy(
                medianTimeToFirstComment = ReviewerMetrics.medianDuration(
                    raw.flatMap { it.datedFirstComments.map { d -> d.duration } }
                ),
                medianSelfResolveTime = ReviewerMetrics.medianDuration(
                    raw.flatMap { it.datedSelfResolveDelays.map { d -> d.duration } }
                )
            )
            // Username breaks ties so equal scores stay in a stable order.
        }.sortedWith(compareByDescending<CrossTeamLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })

        // Assign positions
        return aggregated.mapIndexed { index, entry -> entry.copy(position = index + 1) }
    }

    private fun buildTeamComparison(projectStats: Map<Long, ProjectStatsResult>): List<TeamComparisonStats> {
        return projectStats.values.map { stats ->
            val topEntry = stats.entries.firstOrNull()
            // Pooled median over the raw per-MR values of the team's reviewers.
            val medianResponseTime = ReviewerMetrics.medianDuration(
                stats.rawMetrics.values.flatMap { it.datedFirstComments.map { d -> d.duration } }
            )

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
                medianResponseTime = medianResponseTime,
                qualityScore = avgQuality * 20, // Convert to 0-100 scale
                topPerformer = topEntry?.user,
                topPerformerScore = topEntry?.engagementScore ?: 0.0,
                badgesEarned = badgesEarned,
                avgStreak = avgStreak,
                activeReviewers = stats.entries.size
            )
            // Team name breaks ties so equal scores stay in a stable order.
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

        // Fastest (by median time to first comment)
        leaderboard
            .filter { it.medianTimeToFirstComment != null }
            .minByOrNull { it.medianTimeToFirstComment!!.toMillis() }
            ?.let { entry ->
                val medianTime = entry.medianTimeToFirstComment!!
                result.add(TopPerformerByCategory(
                    category = "Самый быстрый",
                    categoryIcon = "⚡",
                    user = entry.user,
                    teamName = projectNames[entry.projectId] ?: entry.teamName,
                    value = medianTime.toMinutes().toDouble(),
                    valueText = formatDuration(medianTime)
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
        // Shared-formula counterparts of the leaderboard pipeline, see ReviewerMetrics.
        val firstComments: ReviewerMetrics.FirstCommentsByMr = ReviewerMetrics.FirstCommentsByMr()
        val datedSelfResolveDelays: MutableList<DatedDuration> = mutableListOf()
    }

    private fun isInDateRange(date: LocalDate, start: LocalDate, end: LocalDate): Boolean =
        !date.isBefore(start) && !date.isAfter(end)

    private fun formatDuration(duration: Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
    }
}
