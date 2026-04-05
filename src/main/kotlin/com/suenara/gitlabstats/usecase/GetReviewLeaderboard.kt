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
 * Collects review statistics for leaderboard generation.
 *
 * Key metrics:
 * - Engagement Score: approves*1 + threads*3 + comments*1
 * - MR Coverage: % of team MRs where reviewer was active
 * - Author Diversity: % of unique authors reviewed
 * - Review Quality: threads per approve
 * - Streak: consecutive days with activity (weekends don't break)
 */
class GetReviewLeaderboard(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
    private val discussionRepository: DiscussionRepository,
    private val mrFilter: MrFilter = DefaultMrFilter(),
    private val userFilter: UserFilter = BotUserFilter()
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME

    /**
     * Period quantum for tracking current progress.
     */
    enum class Period {
        DAY, WEEK, TWO_WEEKS, MONTH;

        companion object {
            fun fromString(value: String?): Period = when (value?.lowercase()) {
                "day", "daily" -> DAY
                "week", "weekly" -> WEEK
                "two-weeks", "two-week", "biweekly" -> TWO_WEEKS
                "month", "monthly" -> MONTH
                else -> WEEK // Default to week
            }
        }

        fun getQuantumStart(periodEnd: LocalDate): LocalDate = when (this) {
            DAY -> periodEnd
            WEEK -> periodEnd.minusDays(6) // 7 days including end
            TWO_WEEKS -> periodEnd.minusDays(13) // 14 days including end
            MONTH -> periodEnd.minusDays(29) // 30 days including end
        }
    }

    private data class MrProcessingResult(
        val mrIid: Long,
        val authorId: Long,
        val mrCreatedAt: LocalDateTime,
        val discussions: List<Discussion>,
        val approvalStatus: ApprovalStatus?
    )

    suspend operator fun invoke(
        projectName: String,
        fromDate: String? = null,
        toDate: String? = null,
        period: String? = null,
        excludeUsers: Set<String> = emptySet(),
        includeUsers: Set<String> = emptySet()
    ): ReviewLeaderboardResult {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate, period, excludeUsers, includeUsers)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null,
        period: String? = null,
        excludeUsers: Set<String> = emptySet(),
        includeUsers: Set<String> = emptySet()
    ): ReviewLeaderboardResult {
        L.info("Fetching merge requests for leaderboard...")

        val periodStart = fromDate?.let { LocalDate.parse(it) } ?: LocalDate.now().minusMonths(1)
        val periodEnd = toDate?.let { LocalDate.parse(it) } ?: LocalDate.now()

        val periodType = Period.fromString(period)
        val quantumStart = periodType.getQuantumStart(periodEnd)
        val quantumEnd = periodEnd

        // Build combined user filter
        val effectiveFilter = when {
            includeUsers.isNotEmpty() -> {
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
            else -> userFilter
        }

        // Fetch all MRs in period
        val query = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = fromDate,
            createdBefore = toDate
        )
        val allMergeRequests = mergeRequestRepository.getAll(projectId, query)
        L.info("Found ${allMergeRequests.size} merge requests")

        // Filter MRs
        val mergeRequests = allMergeRequests.filterNot { mr ->
            (mr.state == MergeRequest.State.MERGED && mrFilter.shouldExclude(mr)) ||
            effectiveFilter.shouldExclude(mr.author)
        }
        L.info("After filtering: ${mergeRequests.size} merge requests")

        // Get unique authors (team members who created MRs)
        val authorIds = mergeRequests.map { it.author.id }.toSet()
        L.info("Found ${authorIds.size} unique authors")

        // Process MRs in parallel
        val results = mergeRequests.asFlow()
            .concurrentMapWithProgress(concurrency = 4, total = mergeRequests.size, logInterval = 50) { mr ->
                processMergeRequest(projectId, mr)
            }
            .toList()

        L.info("Finished processing MRs, calculating reviewer stats...")

        // Aggregate by reviewer with date tracking
        val reviewerStats = mutableMapOf<Long, ReviewerStatsBuilder>()

        results.forEach { result ->
            val mr = mergeRequests.find { it.iid == result.mrIid } ?: return@forEach

            // Process discussions (threads and comments)
            result.discussions.forEach { discussion ->
                if (discussion.individualNote) {
                    // Single comment (not a thread)
                    discussion.notes.forEach { note ->
                        if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                            val builder = reviewerStats.getOrPut(note.author.id) {
                                ReviewerStatsBuilder(note.author.id)
                            }

                            val noteDate = parseDate(note.createdAt)
                            if (noteDate != null && isInDateRange(noteDate, periodStart, periodEnd)) {
                                builder.comments++
                                builder.datedComments.add(DatedActivity(noteDate))
                                builder.mrIdsWithActivity.add(result.mrIid)
                                builder.authorIdsReviewed.add(result.authorId)
                                builder.datedMrActivity.add(DatedMrActivity(result.mrIid, noteDate))
                                builder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, noteDate))

                                if (note.body.length >= DETAILED_COMMENT_THRESHOLD) {
                                    builder.detailedComments++
                                    builder.datedDetailedComments.add(DatedActivity(noteDate))
                                }

                                builder.dailyActivity[noteDate] =
                                    builder.dailyActivity.getOrDefault(noteDate, 0) + 1
                            }
                        }
                    }
                } else {
                    // Thread (multiple notes)
                    val firstNote = discussion.notes.firstOrNull() ?: return@forEach

                    if (!firstNote.system && !effectiveFilter.shouldExclude(firstNote.author)) {
                        val threadAuthorId = firstNote.author.id
                        val builder = reviewerStats.getOrPut(threadAuthorId) {
                            ReviewerStatsBuilder(threadAuthorId)
                        }

                        val threadDate = parseDate(firstNote.createdAt)
                        if (threadDate != null && isInDateRange(threadDate, periodStart, periodEnd)) {
                            builder.threads++
                            builder.datedThreads.add(DatedActivity(threadDate))
                            builder.mrIdsWithActivity.add(result.mrIid)
                            builder.authorIdsReviewed.add(result.authorId)
                            builder.datedMrActivity.add(DatedMrActivity(result.mrIid, threadDate))
                            builder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, threadDate))

                            // Count all notes in thread as comments
                            discussion.notes.forEach { note ->
                                if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                                    val noteBuilder = reviewerStats.getOrPut(note.author.id) {
                                        ReviewerStatsBuilder(note.author.id)
                                    }

                                    val noteDate = parseDate(note.createdAt)
                                    if (noteDate != null && isInDateRange(noteDate, periodStart, periodEnd)) {
                                        noteBuilder.comments++
                                        noteBuilder.datedComments.add(DatedActivity(noteDate))
                                        noteBuilder.mrIdsWithActivity.add(result.mrIid)
                                        noteBuilder.authorIdsReviewed.add(result.authorId)
                                        noteBuilder.datedMrActivity.add(DatedMrActivity(result.mrIid, noteDate))
                                        noteBuilder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, noteDate))

                                        if (note.body.length >= DETAILED_COMMENT_THRESHOLD) {
                                            noteBuilder.detailedComments++
                                            noteBuilder.datedDetailedComments.add(DatedActivity(noteDate))
                                        }

                                        noteBuilder.dailyActivity[noteDate] =
                                            noteBuilder.dailyActivity.getOrDefault(noteDate, 0) + 1
                                    }
                                }
                            }

                            // Track time to first comment for thread author
                            if (firstNote.author.id == threadAuthorId) {
                                val timeToComment = Duration.between(result.mrCreatedAt, parseDateTime(firstNote.createdAt))
                                if (!timeToComment.isNegative) {
                                    builder.firstCommentTimes.add(timeToComment)
                                }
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

                    val approvedAt = result.approvalStatus.updatedAt
                    val approveDate = parseDate(approvedAt)

                    if (approveDate != null && isInDateRange(approveDate, periodStart, periodEnd)) {
                        builder.approves++
                        builder.datedApproves.add(DatedActivity(approveDate))
                        builder.mrIdsWithActivity.add(result.mrIid)
                        builder.authorIdsReviewed.add(result.authorId)
                        builder.datedMrActivity.add(DatedMrActivity(result.mrIid, approveDate))
                        builder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, approveDate))
                        builder.dailyActivity[approveDate] =
                            builder.dailyActivity.getOrDefault(approveDate, 0) + 1
                    }
                }
            }
        }

        // Build entries with calculated metrics
        val totalMrCount = mergeRequests.size
        val totalAuthorCount = authorIds.size

        val entries = reviewerStats.map { (userId, builder) ->
            val user = try {
                userRepository.getUser(userId)
            } catch (e: Exception) {
                User(id = userId, username = "unknown", name = "Unknown", state = "active", avatarUrl = "", webUrl = "")
            }

            buildLeaderboardEntry(
                user = user,
                builder = builder,
                totalMrCount = totalMrCount,
                totalAuthorCount = totalAuthorCount,
                periodStart = periodStart,
                periodEnd = periodEnd
            )
        }
            .filterNot { effectiveFilter.shouldExclude(it.user) }
            .sortedByDescending { it.engagementScore }

        // Calculate quantum entries with proper recalculation
        val quantumMrCount = mergeRequests.count { mr ->
            val created = parseDate(mr.createdAt)
            created != null && isInDateRange(created, quantumStart, quantumEnd)
        }
        val quantumAuthorCount = mergeRequests
            .filter { mr ->
                val created = parseDate(mr.createdAt)
                created != null && isInDateRange(created, quantumStart, quantumEnd)
            }
            .map { it.author.id }
            .toSet()
            .size

        val quantumEntries = calculateQuantumEntries(
            entries = entries,
            quantumStart = quantumStart,
            quantumEnd = quantumEnd,
            quantumMrCount = quantumMrCount,
            quantumAuthorCount = quantumAuthorCount
        )

        // Calculate team stats
        val teamStats = calculateTeamStats(entries, periodStart, periodEnd)

        // Assign positions
        val positionedEntries = entries.mapIndexed { index, entry ->
            entry.copy(position = index + 1)
        }

        val positionedQuantumEntries = quantumEntries.mapIndexed { index, entry ->
            entry.copy(position = index + 1)
        }

        return ReviewLeaderboardResult(
            periodStart = periodStart,
            periodEnd = periodEnd,
            quantumStart = quantumStart,
            quantumEnd = quantumEnd,
            entries = positionedEntries,
            quantumEntries = positionedQuantumEntries,
            totalMrCount = totalMrCount,
            totalAuthorCount = totalAuthorCount,
            quantumMrCount = quantumMrCount,
            quantumAuthorCount = quantumAuthorCount,
            teamStats = teamStats
        )
    }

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

    private fun buildLeaderboardEntry(
        user: User,
        builder: ReviewerStatsBuilder,
        totalMrCount: Int,
        totalAuthorCount: Int,
        periodStart: LocalDate,
        periodEnd: LocalDate
    ): ReviewLeaderboardEntry {
        val stats = ReviewerStats(
            user = user,
            approves = builder.approves,
            threads = builder.threads,
            comments = builder.comments,
            detailedComments = builder.detailedComments,
            mrIdsWithActivity = builder.mrIdsWithActivity.toSet(),
            authorIdsReviewed = builder.authorIdsReviewed.toSet(),
            dailyActivity = builder.dailyActivity.toMap(),
            firstCommentTimes = builder.firstCommentTimes.toList(),
            datedApproves = builder.datedApproves.toList(),
            datedThreads = builder.datedThreads.toList(),
            datedComments = builder.datedComments.toList(),
            datedDetailedComments = builder.datedDetailedComments.toList(),
            datedMrActivity = builder.datedMrActivity.toList(),
            datedAuthorActivity = builder.datedAuthorActivity.toList()
        )

        return buildEntryFromStats(stats, totalMrCount, totalAuthorCount, periodEnd)
    }

    private fun buildEntryFromStats(
        stats: ReviewerStats,
        totalMrCount: Int,
        totalAuthorCount: Int,
        periodEnd: LocalDate
    ): ReviewLeaderboardEntry {
        // Calculate metrics
        val engagementScore = stats.approves * 1.0 + stats.threads * 3.0 + stats.comments * 1.0
        val mrCoverage = if (totalMrCount > 0) {
            stats.mrIdsWithActivity.size.toDouble() / totalMrCount * 100.0
        } else 0.0
        val authorDiversity = if (totalAuthorCount > 0) {
            stats.authorIdsReviewed.size.toDouble() / totalAuthorCount * 100.0
        } else 0.0
        val reviewQuality = if (stats.approves > 0) {
            stats.threads.toDouble() / stats.approves
        } else 0.0
        val avgTimeToFirstComment = if (stats.firstCommentTimes.isNotEmpty()) {
            Duration.ofMillis(stats.firstCommentTimes.map { it.toMillis() }.average().toLong())
        } else null

        val currentStreak = StreakCalculator.calculateCurrentStreak(stats.dailyActivity, periodEnd)
        val maxStreak = StreakCalculator.calculateMaxStreak(stats.dailyActivity)

        // Assign badges with levels
        val badges = mutableListOf<BadgeWithLevel>()

        // Quality Guardian - threads per approve
        if (stats.approves > 0) {
            val qualityLevel = Badge.findLevel(Badge.QUALITY_GUARDIAN, reviewQuality)
            if (qualityLevel != null) {
                badges.add(BadgeWithLevel(Badge.QUALITY_GUARDIAN, qualityLevel, reviewQuality))
            }
        }

        // MR Hunter - coverage
        val coverageLevel = Badge.findLevel(Badge.MR_HUNTER, mrCoverage)
        if (coverageLevel != null) {
            badges.add(BadgeWithLevel(Badge.MR_HUNTER, coverageLevel, mrCoverage))
        }

        // Team Player - diversity
        val diversityLevel = Badge.findLevel(Badge.TEAM_PLAYER, authorDiversity)
        if (diversityLevel != null) {
            badges.add(BadgeWithLevel(Badge.TEAM_PLAYER, diversityLevel, authorDiversity))
        }

        // Streak Master
        val streakLevel = Badge.findLevel(Badge.STREAK_MASTER, currentStreak.toDouble())
        if (streakLevel != null) {
            badges.add(BadgeWithLevel(Badge.STREAK_MASTER, streakLevel, currentStreak.toDouble()))
        }

        // Speedy Reviewer - lower is better (inverted threshold check)
        if (avgTimeToFirstComment != null) {
            val hours = avgTimeToFirstComment.toHours() + avgTimeToFirstComment.toMinutesPart() / 60.0
            val speedyLevel = Badge.findLevelInverse(Badge.SPEEDY_REVIEWER, hours)
            if (speedyLevel != null) {
                badges.add(BadgeWithLevel(Badge.SPEEDY_REVIEWER, speedyLevel, hours))
            }
        }

        // Mentor - detailed comments ratio
        if (stats.comments > 0) {
            val detailedRatio = stats.detailedComments.toDouble() / stats.comments * 100.0
            val mentorLevel = Badge.findLevel(Badge.MENTOR, detailedRatio)
            if (mentorLevel != null) {
                badges.add(BadgeWithLevel(Badge.MENTOR, mentorLevel, detailedRatio))
            }
        }

        // Approval Machine
        val approvalLevel = Badge.findLevel(Badge.APPROVAL_MACHINE, stats.approves.toDouble())
        if (approvalLevel != null) {
            badges.add(BadgeWithLevel(Badge.APPROVAL_MACHINE, approvalLevel, stats.approves.toDouble()))
        }

        // Thread Starter
        val threadLevel = Badge.findLevel(Badge.THREAD_STARTER, stats.threads.toDouble())
        if (threadLevel != null) {
            badges.add(BadgeWithLevel(Badge.THREAD_STARTER, threadLevel, stats.threads.toDouble()))
        }

        // Commentator
        val commentLevel = Badge.findLevel(Badge.COMMENTATOR, stats.comments.toDouble())
        if (commentLevel != null) {
            badges.add(BadgeWithLevel(Badge.COMMENTATOR, commentLevel, stats.comments.toDouble()))
        }

        // Engagement Champion
        val engagementLevel = Badge.findLevel(Badge.ENGAGEMENT_CHAMPION, engagementScore)
        if (engagementLevel != null) {
            badges.add(BadgeWithLevel(Badge.ENGAGEMENT_CHAMPION, engagementLevel, engagementScore))
        }

        // === NEW FUN BADGES ===

        // MR Hoarder - unique MRs with activity
        val hoarderLevel = Badge.findLevel(Badge.MR_HOARDER, stats.mrIdsWithActivity.size.toDouble())
        if (hoarderLevel != null) {
            badges.add(BadgeWithLevel(Badge.MR_HOARDER, hoarderLevel, stats.mrIdsWithActivity.size.toDouble()))
        }

        // Perfectionist - threads to comments ratio (high = detailed reviews)
        if (stats.comments > 10) {
            val threadToCommentRatio = stats.threads.toDouble() / stats.comments.toDouble()
            val perfectionistLevel = Badge.findLevel(Badge.PERFECTIONIST, threadToCommentRatio)
            if (perfectionistLevel != null) {
                badges.add(BadgeWithLevel(Badge.PERFECTIONIST, perfectionistLevel, threadToCommentRatio))
            }
        }

        // Ghost Reviewer - many approves, few comments (approves/comments ratio high)
        if (stats.comments > 0 && stats.approves > 10) {
            val ghostRatio = stats.approves.toDouble() / stats.comments.toDouble()
            val ghostLevel = Badge.findLevel(Badge.GHOST_REVIEWER, ghostRatio)
            if (ghostLevel != null) {
                badges.add(BadgeWithLevel(Badge.GHOST_REVIEWER, ghostLevel, ghostRatio))
            }
        }

        // Curious Cat - diversity × coverage combined score
        val curiousScore = (mrCoverage * authorDiversity) / 100.0
        val curiousLevel = Badge.findLevel(Badge.CURIOUS_CAT, curiousScore)
        if (curiousLevel != null) {
            badges.add(BadgeWithLevel(Badge.CURIOUS_CAT, curiousLevel, curiousScore))
        }

        // Swiss Knife - balanced activity (all three: approves, threads, comments)
        if (stats.approves > 0 && stats.threads > 0 && stats.comments > 0) {
            val total = stats.approves + stats.threads + stats.comments
            val balance = 1.0 - (
                kotlin.math.abs(stats.approves.toDouble() / total - 0.33) +
                kotlin.math.abs(stats.threads.toDouble() / total - 0.33) +
                kotlin.math.abs(stats.comments.toDouble() / total - 0.33)
            ) / 1.34 // Normalize to 0-1
            if (balance > 0) {
                val swissLevel = Badge.findLevel(Badge.SWISS_KNIFE, balance)
                if (swissLevel != null) {
                    badges.add(BadgeWithLevel(Badge.SWISS_KNIFE, swissLevel, balance))
                }
            }
        }

        return ReviewLeaderboardEntry(
            position = 0, // Will be set later
            user = stats.user,
            engagementScore = engagementScore,
            mrCoverage = mrCoverage,
            authorDiversity = authorDiversity,
            reviewQuality = reviewQuality,
            avgTimeToFirstComment = avgTimeToFirstComment,
            streak = currentStreak,
            maxStreak = maxStreak,
            badges = badges.sortedByDescending { it.level.level },
            stats = stats
        )
    }

    private fun calculateQuantumEntries(
        entries: List<ReviewLeaderboardEntry>,
        quantumStart: LocalDate,
        quantumEnd: LocalDate,
        quantumMrCount: Int,
        quantumAuthorCount: Int
    ): List<ReviewLeaderboardEntry> {
        return entries
            .map { entry ->
                // Filter dated data to quantum period
                val quantumApproves = entry.stats.datedApproves.count { isInDateRange(it.date, quantumStart, quantumEnd) }
                val quantumThreads = entry.stats.datedThreads.count { isInDateRange(it.date, quantumStart, quantumEnd) }
                val quantumComments = entry.stats.datedComments.count { isInDateRange(it.date, quantumStart, quantumEnd) }
                val quantumDetailedComments = entry.stats.datedDetailedComments.count { isInDateRange(it.date, quantumStart, quantumEnd) }

                val quantumMrIds = entry.stats.datedMrActivity
                    .filter { isInDateRange(it.date, quantumStart, quantumEnd) }
                    .map { it.mrId }
                    .toSet()

                val quantumAuthorIds = entry.stats.datedAuthorActivity
                    .filter { isInDateRange(it.date, quantumStart, quantumEnd) }
                    .map { it.authorId }
                    .toSet()

                val quantumActivity = entry.stats.dailyActivity.filter { (date, _) ->
                    isInDateRange(date, quantumStart, quantumEnd)
                }

                // Create new stats for quantum period
                val quantumStats = ReviewerStats(
                    user = entry.user,
                    approves = quantumApproves,
                    threads = quantumThreads,
                    comments = quantumComments,
                    detailedComments = quantumDetailedComments,
                    mrIdsWithActivity = quantumMrIds,
                    authorIdsReviewed = quantumAuthorIds,
                    dailyActivity = quantumActivity,
                    firstCommentTimes = entry.stats.firstCommentTimes, // Keep original times
                    datedApproves = entry.stats.datedApproves.filter { isInDateRange(it.date, quantumStart, quantumEnd) },
                    datedThreads = entry.stats.datedThreads.filter { isInDateRange(it.date, quantumStart, quantumEnd) },
                    datedComments = entry.stats.datedComments.filter { isInDateRange(it.date, quantumStart, quantumEnd) },
                    datedDetailedComments = entry.stats.datedDetailedComments.filter { isInDateRange(it.date, quantumStart, quantumEnd) },
                    datedMrActivity = entry.stats.datedMrActivity.filter { isInDateRange(it.date, quantumStart, quantumEnd) },
                    datedAuthorActivity = entry.stats.datedAuthorActivity.filter { isInDateRange(it.date, quantumStart, quantumEnd) }
                )

                buildEntryFromStats(quantumStats, quantumMrCount, quantumAuthorCount, quantumEnd)
            }
            .filter { it.stats.approves > 0 || it.stats.threads > 0 || it.stats.comments > 0 }
            .sortedByDescending { it.engagementScore }
    }

    private fun calculateTeamStats(
        entries: List<ReviewLeaderboardEntry>,
        periodStart: LocalDate,
        periodEnd: LocalDate
    ): TeamStats {
        if (entries.isEmpty()) {
            return TeamStats(
                avgEngagementScore = 0.0,
                avgMrCoverage = 0.0,
                avgAuthorDiversity = 0.0,
                mostActiveDay = null,
                mostQuietDay = null
            )
        }

        val avgEngagement = entries.map { it.engagementScore }.average()
        val avgCoverage = entries.map { it.mrCoverage }.average()
        val avgDiversity = entries.map { it.authorDiversity }.average()

        // Find most active and quiet days across all reviewers
        val allDailyActivity = mutableMapOf<LocalDate, Int>()
        entries.forEach { entry ->
            entry.stats.dailyActivity.forEach { (date, count) ->
                allDailyActivity[date] = allDailyActivity.getOrDefault(date, 0) + count
            }
        }

        val mostActiveDay = allDailyActivity.maxByOrNull { it.value }?.key
        val mostQuietDay = allDailyActivity.filter { it.value > 0 }.minByOrNull { it.value }?.key

        return TeamStats(
            avgEngagementScore = avgEngagement,
            avgMrCoverage = avgCoverage,
            avgAuthorDiversity = avgDiversity,
            mostActiveDay = mostActiveDay,
            mostQuietDay = mostQuietDay
        )
    }

    private fun parseDate(dateTimeStr: String): LocalDate? {
        return try {
            parseDateTime(dateTimeStr)?.toLocalDate()
        } catch (e: Exception) {
            null
        }
    }

    private fun parseDateTime(dateTimeStr: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(dateTimeStr, isoFormatter)
        } catch (e: Exception) {
            null
        }
    }

    private fun isInDateRange(date: LocalDate, start: LocalDate, end: LocalDate): Boolean {
        return !date.isBefore(start) && !date.isAfter(end)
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
        // Dated tracking for quantum calculations
        val datedApproves: MutableList<DatedActivity> = mutableListOf()
        val datedThreads: MutableList<DatedActivity> = mutableListOf()
        val datedComments: MutableList<DatedActivity> = mutableListOf()
        val datedDetailedComments: MutableList<DatedActivity> = mutableListOf()
        val datedMrActivity: MutableList<DatedMrActivity> = mutableListOf()
        val datedAuthorActivity: MutableList<DatedAuthorActivity> = mutableListOf()
    }

    companion object {
        private const val DETAILED_COMMENT_THRESHOLD = 150
    }
}
