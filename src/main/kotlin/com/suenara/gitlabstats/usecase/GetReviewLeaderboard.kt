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
        excludeUsers: Set<String> = emptySet(),
        includeUsers: Set<String> = emptySet()
    ): ReviewLeaderboardResult {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate, excludeUsers, includeUsers)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null,
        excludeUsers: Set<String> = emptySet(),
        includeUsers: Set<String> = emptySet()
    ): ReviewLeaderboardResult {
        L.info("Fetching merge requests for leaderboard...")

        // Master window: explicit from_date/to_date for retro reports, otherwise "all
        // time" via the early sentinel date. Always bounded by explicit dates: the
        // repository's ALL-state query only takes the cache early-return path when NO
        // date filters are present, and that path serves merged MRs only - opened MRs
        // would be silently lost (see ReportInterval.ALL_TIME_START).
        val periodStart = fromDate?.let { LocalDate.parse(it) } ?: ReportInterval.ALL_TIME_START
        val periodEnd = toDate?.let { LocalDate.parse(it) } ?: LocalDate.now()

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
            createdAfter = periodStart.toString(),
            createdBefore = periodEnd.toString()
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

        // Results come from these very MRs, so the check is purely defensive - but it
        // must not be a find-per-result (O(n^2)); a set gives O(1) and no unused local.
        val mergeRequestIids = mergeRequests.mapTo(mutableSetOf()) { it.iid }
        results.forEach { result ->
            if (result.mrIid !in mergeRequestIids) return@forEach

            // Process discussions (threads and comments)
            result.discussions.forEach { discussion ->
                if (discussion.individualNote) {
                    // Single comment (not a thread)
                    discussion.notes.forEach { note ->
                        if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                            val builder = reviewerStats.getOrPut(note.author.id) {
                                ReviewerStatsBuilder(note.author.id)
                            }

                            val noteDateTime = parseDateTime(note.createdAt)
                            val noteDate = noteDateTime?.toLocalDate()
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
                                builder.recordNightOwlAndMarathonHit(noteDate, noteDateTime, result.mrIid)
                                ReviewerMetrics.offerFirstComment(builder.firstComments, result.mrIid, result.mrCreatedAt, noteDateTime)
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

                        // Self-resolve delay is dated by the RESOLVE, not by the thread
                        // creation - a resolve can land much later than the thread; the
                        // master-window filter therefore applies to the resolve date.
                        // Recorded before the thread-date check below on purpose.
                        ReviewerMetrics.selfResolveDelay(discussion)?.let { fact ->
                            if (isInDateRange(fact.date, periodStart, periodEnd)) {
                                builder.datedSelfResolveDelays.add(fact)
                            }
                        }

                        val threadDateTime = parseDateTime(firstNote.createdAt)
                        val threadDate = threadDateTime?.toLocalDate()
                        if (threadDate != null && isInDateRange(threadDate, periodStart, periodEnd)) {
                            builder.threads++
                            builder.datedThreads.add(DatedActivity(threadDate))
                            builder.mrIdsWithActivity.add(result.mrIid)
                            builder.authorIdsReviewed.add(result.authorId)
                            builder.datedMrActivity.add(DatedMrActivity(result.mrIid, threadDate))
                            builder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, threadDate))
                            builder.recordNightOwlAndMarathonHit(threadDate, threadDateTime, result.mrIid)

                            // Count all notes in thread as comments
                            discussion.notes.forEach { note ->
                                if (!note.system && !effectiveFilter.shouldExclude(note.author)) {
                                    val noteBuilder = reviewerStats.getOrPut(note.author.id) {
                                        ReviewerStatsBuilder(note.author.id)
                                    }

                                    val noteDateTime = parseDateTime(note.createdAt)
                                    val noteDate = noteDateTime?.toLocalDate()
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
                                        noteBuilder.recordNightOwlAndMarathonHit(noteDate, noteDateTime, result.mrIid)
                                        // Offered to EVERY note author (replies in someone else's
                                        // thread included) - exactly the "any comment counts"
                                        // semantics of the metric.
                                        ReviewerMetrics.offerFirstComment(noteBuilder.firstComments, result.mrIid, result.mrCreatedAt, noteDateTime)
                                    }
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
                    val approveDateTime = parseDateTime(approvedAt)
                    val approveDate = approveDateTime?.toLocalDate()

                    if (approveDate != null && isInDateRange(approveDate, periodStart, periodEnd)) {
                        builder.approves++
                        builder.datedApproves.add(DatedActivity(approveDate))
                        builder.mrIdsWithActivity.add(result.mrIid)
                        builder.authorIdsReviewed.add(result.authorId)
                        builder.datedMrActivity.add(DatedMrActivity(result.mrIid, approveDate))
                        builder.datedAuthorActivity.add(DatedAuthorActivity(result.authorId, approveDate))
                        builder.dailyActivity[approveDate] =
                            builder.dailyActivity.getOrDefault(approveDate, 0) + 1
                        builder.recordNightOwlAndMarathonHit(approveDate, approveDateTime, result.mrIid)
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
            // Username breaks ties so equal scores keep a stable order between runs (td-010).
            .sortedWith(compareByDescending<ReviewLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })

        // Assign positions
        val positionedEntries = entries.mapIndexed { index, entry ->
            entry.copy(position = index + 1)
        }

        // In-page interval slices: every dated list is filtered to the window and the
        // entries are rebuilt from the filtered stats, so each tab is a full recalc,
        // not a cosmetic subset of the master table.
        // A retro report (explicit from_date/to_date) gets a single CUSTOM slice reusing
        // the master entries as-is - the master data is already bounded to the requested
        // window, so wider tabs would relabel that same data as "all time" etc.
        val sliceWindows = ReportIntervals.windowsFor(fromDate, toDate)
        val customWindow = sliceWindows.singleOrNull()?.takeIf { it.interval == ReportInterval.CUSTOM }
        val slices = if (customWindow != null) {
            listOf(
                LeaderboardSlice(
                    window = customWindow,
                    entries = positionedEntries,
                    mrCount = totalMrCount,
                    authorCount = totalAuthorCount
                )
            )
        } else {
            // Created dates are parsed once and reused by every window (the MR list is
            // the same for all slices, only the window bounds differ).
            val mrsWithCreatedDate: List<Pair<MergeRequest, LocalDate>> = mergeRequests.mapNotNull { mr ->
                parseDate(mr.createdAt)?.let { mr to it }
            }
            sliceWindows.map { window ->
                val windowMrs = mrsWithCreatedDate.filter { (_, created) ->
                    isInDateRange(created, window.start, window.end)
                }
                val sliceMrCount = windowMrs.size
                val sliceAuthorCount = windowMrs.map { it.first.author.id }.toSet().size

                val sliceEntries = calculateSliceEntries(
                    entries = positionedEntries,
                    windowStart = window.start,
                    windowEnd = window.end,
                    sliceMrCount = sliceMrCount,
                    sliceAuthorCount = sliceAuthorCount
                ).mapIndexed { index, entry -> entry.copy(position = index + 1) }

                LeaderboardSlice(
                    window = window,
                    entries = sliceEntries,
                    mrCount = sliceMrCount,
                    authorCount = sliceAuthorCount
                )
            }
        }

        // Calculate team stats
        val teamStats = calculateTeamStats(entries, periodStart, periodEnd)

        return ReviewLeaderboardResult(
            periodStart = periodStart,
            periodEnd = periodEnd,
            entries = positionedEntries,
            slices = slices,
            totalMrCount = totalMrCount,
            totalAuthorCount = totalAuthorCount,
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
            datedFirstComments = builder.firstComments.toList(),
            lateNightActivityCount = builder.datedLateNightActivity.size,
            totalMrEngagementHours = sumMrEngagementHours(builder.datedMrActivitySpan),
            datedApproves = builder.datedApproves.toList(),
            datedThreads = builder.datedThreads.toList(),
            datedComments = builder.datedComments.toList(),
            datedDetailedComments = builder.datedDetailedComments.toList(),
            datedMrActivity = builder.datedMrActivity.toList(),
            datedAuthorActivity = builder.datedAuthorActivity.toList(),
            datedLateNightActivity = builder.datedLateNightActivity.toList(),
            datedMrActivitySpan = builder.datedMrActivitySpan.toList(),
            datedSelfResolveDelays = builder.datedSelfResolveDelays.toList()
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
        val medianTimeToFirstComment = ReviewerMetrics.medianDuration(
            stats.datedFirstComments.map { it.duration }
        )
        val medianSelfResolveTime = ReviewerMetrics.medianDuration(
            stats.datedSelfResolveDelays.map { it.duration }
        )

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
        if (medianTimeToFirstComment != null) {
            val hours = medianTimeToFirstComment.toHours() + medianTimeToFirstComment.toMinutesPart() / 60.0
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

        // Night Owl - activity count after LATE_NIGHT_HOUR_START
        val nightOwlLevel = Badge.findLevel(Badge.NIGHT_OWL, stats.lateNightActivityCount.toDouble())
        if (nightOwlLevel != null) {
            badges.add(BadgeWithLevel(Badge.NIGHT_OWL, nightOwlLevel, stats.lateNightActivityCount.toDouble()))
        }

        // Marathon Runner - total time spent across MRs (first-to-last comment span, summed per MR)
        val marathonLevel = Badge.findLevel(Badge.MARATHON_RUNNER, stats.totalMrEngagementHours)
        if (marathonLevel != null) {
            badges.add(BadgeWithLevel(Badge.MARATHON_RUNNER, marathonLevel, stats.totalMrEngagementHours))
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
            medianTimeToFirstComment = medianTimeToFirstComment,
            medianSelfResolveTime = medianSelfResolveTime,
            streak = currentStreak,
            maxStreak = maxStreak,
            badges = badges.sortedByDescending { it.level.level },
            stats = stats
        )
    }

    /**
     * Recalculates entries for an interval window: every dated list of each entry is
     * filtered to [windowStart]..[windowEnd] (both inclusive) and the entry is rebuilt
     * from the filtered stats, exactly like the master entries. Reviewers without any
     * activity in the window are dropped.
     */
    private fun calculateSliceEntries(
        entries: List<ReviewLeaderboardEntry>,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        sliceMrCount: Int,
        sliceAuthorCount: Int
    ): List<ReviewLeaderboardEntry> {
        return entries
            .map { entry ->
                // Filter dated data to the window - each list is filtered once and the
                // counters below read the filtered lists' sizes.
                val sliceApprovesList = entry.stats.datedApproves.filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceThreadsList = entry.stats.datedThreads.filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceCommentsList = entry.stats.datedComments.filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceDetailedCommentsList = entry.stats.datedDetailedComments.filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceMrActivityList = entry.stats.datedMrActivity.filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceAuthorActivityList = entry.stats.datedAuthorActivity.filter { isInDateRange(it.date, windowStart, windowEnd) }

                val sliceMrIds = sliceMrActivityList.map { it.mrId }.toSet()
                val sliceAuthorIds = sliceAuthorActivityList.map { it.authorId }.toSet()

                val sliceActivity = entry.stats.dailyActivity.filter { (date, _) ->
                    isInDateRange(date, windowStart, windowEnd)
                }

                val sliceLateNightActivity = entry.stats.datedLateNightActivity
                    .filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceMrActivitySpan = entry.stats.datedMrActivitySpan
                    .filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceFirstComments = entry.stats.datedFirstComments
                    .filter { isInDateRange(it.date, windowStart, windowEnd) }
                val sliceSelfResolveDelays = entry.stats.datedSelfResolveDelays
                    .filter { isInDateRange(it.date, windowStart, windowEnd) }

                // Create new stats for the window
                val sliceStats = ReviewerStats(
                    user = entry.user,
                    approves = sliceApprovesList.size,
                    threads = sliceThreadsList.size,
                    comments = sliceCommentsList.size,
                    detailedComments = sliceDetailedCommentsList.size,
                    mrIdsWithActivity = sliceMrIds,
                    authorIdsReviewed = sliceAuthorIds,
                    dailyActivity = sliceActivity,
                    datedFirstComments = sliceFirstComments,
                    lateNightActivityCount = sliceLateNightActivity.size,
                    totalMrEngagementHours = sumMrEngagementHours(sliceMrActivitySpan),
                    datedApproves = sliceApprovesList,
                    datedThreads = sliceThreadsList,
                    datedComments = sliceCommentsList,
                    datedDetailedComments = sliceDetailedCommentsList,
                    datedMrActivity = sliceMrActivityList,
                    datedAuthorActivity = sliceAuthorActivityList,
                    datedLateNightActivity = sliceLateNightActivity,
                    datedMrActivitySpan = sliceMrActivitySpan,
                    datedSelfResolveDelays = sliceSelfResolveDelays
                )

                buildEntryFromStats(sliceStats, sliceMrCount, sliceAuthorCount, windowEnd)
            }
            .filter { it.stats.approves > 0 || it.stats.threads > 0 || it.stats.comments > 0 }
            // Username breaks ties so equal scores keep a stable order between runs (td-010).
            .sortedWith(compareByDescending<ReviewLeaderboardEntry> { it.engagementScore }.thenBy { it.user.username })
    }

    /**
     * Sums (last - first activity timestamp) per MR, in hours. Backs MARATHON_RUNNER: multiple
     * timestamps for the same MR collapse to one span, so a reviewer active across N days on one
     * MR contributes N*24h-ish once, not once per comment.
     */
    private fun sumMrEngagementHours(spans: List<DatedMrActivitySpan>): Double {
        return spans.groupBy { it.mrId }
            .values
            .sumOf { perMr ->
                val first = perMr.minOf { it.dateTime }
                val last = perMr.maxOf { it.dateTime }
                Duration.between(first, last).toMinutes() / 60.0
            }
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
        // Per-MR minimum "time to first comment", see ReviewerMetrics.FirstCommentsByMr.
        val firstComments: ReviewerMetrics.FirstCommentsByMr = ReviewerMetrics.FirstCommentsByMr()
        // Raw self-resolve delays of own threads, see ReviewerMetrics.selfResolveDelay.
        val datedSelfResolveDelays: MutableList<DatedDuration> = mutableListOf()
        // Dated tracking for interval-slice calculations
        val datedApproves: MutableList<DatedActivity> = mutableListOf()
        val datedThreads: MutableList<DatedActivity> = mutableListOf()
        val datedComments: MutableList<DatedActivity> = mutableListOf()
        val datedDetailedComments: MutableList<DatedActivity> = mutableListOf()
        val datedMrActivity: MutableList<DatedMrActivity> = mutableListOf()
        val datedAuthorActivity: MutableList<DatedAuthorActivity> = mutableListOf()
        // Raw per-activity timestamps backing NIGHT_OWL / MARATHON_RUNNER. Kept as flat lists
        // (not pre-aggregated) so calculateSliceEntries can filter by date and recompute the
        // metric per interval window, same as every other dated* field above.
        val datedLateNightActivity: MutableList<DatedActivity> = mutableListOf()
        val datedMrActivitySpan: MutableList<DatedMrActivitySpan> = mutableListOf()

        /**
         * Records one activity (comment, thread or approval) for the two timestamp-based badges:
         * counts it as late-night when it falls inside the night window, and always adds it to the
         * per-MR span list. Does nothing when the timestamp could not be parsed.
         */
        fun recordNightOwlAndMarathonHit(date: LocalDate, dateTime: LocalDateTime?, mrId: Long) {
            if (dateTime == null) return
            if (dateTime.hour >= LATE_NIGHT_HOUR_START || dateTime.hour < LATE_NIGHT_HOUR_END) {
                datedLateNightActivity.add(DatedActivity(date))
            }
            datedMrActivitySpan.add(DatedMrActivitySpan(mrId, date, dateTime))
        }
    }

    companion object {
        private const val DETAILED_COMMENT_THRESHOLD = 150

        // Late-night window for NIGHT_OWL: 22:00 up to 05:59. The upper bound matters - with
        // only "hour >= 22" the deepest night would not count at all, so someone reviewing at
        // 01:30 every night scored zero while a 22:05 commenter maxed the badge out.
        //
        // parseDateTime drops the offset and keeps the wall-clock value from the GitLab API
        // response (typically UTC, "...Z" suffix). So these are UTC hours, not the reviewer's
        // local hours - consistent with how the rest of the app already treats timestamps, but
        // worth knowing when reading the numbers.
        private const val LATE_NIGHT_HOUR_START = 22
        private const val LATE_NIGHT_HOUR_END = 6
    }
}
