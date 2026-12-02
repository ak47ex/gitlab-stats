package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.model.XPConfig
import com.suenara.gitlabstats.repository.discussion.DiscussionRepository
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.concurrentMapWithProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * Kind of daily activity tracked alongside the plain [GetFullUserStats.UserFullStats.dailyActivity]
 * counter. Kept as a separate breakdown (not a replacement) so the existing counter's consumers
 * (StreakCalculator, Quest conditions, CalculateDeveloperXP, ...) are unaffected.
 */
/**
 * Kinds of activity tracked per day.
 *
 * [countsTowardDailyTotal] separates two different things that live in this enum. The first three
 * are distinct events, and their per-day counts add up to `dailyActivity[date]`. The rest are extra
 * labels on those same events - a thread on someone else's MR is recorded as THREAD_CREATED and
 * again as THREADS_ON_OTHERS_MR and COMMENT - because quests need to slice each of those counters
 * to its own window (see CalculateQuests).
 *
 * So anything summing the breakdown to get "activity that day" must filter by this flag, or it
 * double-counts: one such thread would otherwise read as three activities. Reading a single type by
 * key, the way quests do, is unaffected.
 */
enum class ActivityType(val countsTowardDailyTotal: Boolean) {
    THREAD_CREATED(true),
    MR_OPENED(true),
    MR_MERGED(true),
    THREADS_ON_OTHERS_MR(false),
    THREADS_RECEIVED(false),
    APPROVE(false),
    COMMENT(false)
}

/**
 * Collects comprehensive user statistics including:
 * - MR stats (opened/merged/closed)
 * - Threads count (discussions created on others' MRs)
 * - Comments count (total comments, kept for reference)
 * - Approves count (only counted if author has threads in this MR OR changes <= 50 files)
 * - Average MR lifetime (from creation to merge)
 * - Files changed count (changesCount from GitLab API)
 * - LOC changed (parsed from diff - additions + deletions)
 */
class GetFullUserStats(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
    private val discussionRepository: DiscussionRepository,
    private val mrFilter: MrFilter = DefaultMrFilter(),
    private val userFilter: UserFilter = BotUserFilter()
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME

    /**
     * Result of processing a single merge request with parallel API calls.
     */
    private data class MrProcessingResult(
        val mrIid: Long,
        val authorId: Long,
        val discussions: List<com.suenara.gitlabstats.model.Discussion>,
        val approvalStatus: com.suenara.gitlabstats.model.ApprovalStatus?,
        // null - getWithChanges threw and runCatching().getOrNull() swallowed it, so null means
        // "changes unavailable", not "no changes". That MR contributes nothing to files/LOC.
        val changes: ChangesSummary?
    )

    private data class ChangesSummary(
        val changesCount: Long?,
        val hasChangeEntries: Boolean,  // changes?.isNotEmpty() == true
        val locAdded: Long,
        val locDeleted: Long,
        val mergedDate: LocalDate?
    )

    /**
     * Processes a single MR by making parallel requests for changes, discussions, and approvals.
     */
    private suspend fun processMergeRequest(
        projectId: Long,
        mr: MergeRequest
    ): MrProcessingResult = coroutineScope {
        val mrState = mr.state.name.lowercase()
        // Launch parallel requests for each MR
        val changesDeferred = async {
            runCatching { mergeRequestRepository.getWithChanges(projectId, mr.iid, mrState) }.getOrNull()
        }
        val discussionsDeferred = async {
            runCatching { discussionRepository.getMrDiscussions(projectId, mr.iid, mrState) }.getOrNull() ?: emptyList()
        }
        val approvalsDeferred = async {
            runCatching { mergeRequestRepository.getApprovalStatus(projectId, mr.iid, mrState) }.getOrNull()
        }

        // Wait for all requests to complete. The MR with its diff lines is reduced to a
        // small scalar summary right here, so it dies with this call instead of being
        // carried across every MR of the period.
        val mrWithChanges = changesDeferred.await()
        val changesSummary = mrWithChanges?.let { mrChanges ->
            var locAdded = 0L
            var locDeleted = 0L
            mrChanges.changes?.forEach { change ->
                val (additions, deletions) = change.countLines()
                locAdded += additions
                locDeleted += deletions
            }
            val mergedDate = mr.mergedAt?.let {
                try { LocalDateTime.parse(it, isoFormatter).toLocalDate() } catch (e: Exception) { null }
            }
            ChangesSummary(
                changesCount = mrChanges.changesCount,
                hasChangeEntries = mrChanges.changes?.isNotEmpty() == true,
                locAdded = locAdded,
                locDeleted = locDeleted,
                mergedDate = mergedDate
            )
        }

        MrProcessingResult(
            mrIid = mr.iid,
            authorId = mr.author.id,
            discussions = discussionsDeferred.await(),
            approvalStatus = approvalsDeferred.await(),
            changes = changesSummary
        )
    }

    suspend operator fun invoke(
        projectName: String,
        fromDate: String? = null,
        toDate: String? = null
    ): Collection<UserFullStats> {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null
    ): Collection<UserFullStats> {
        L.info("Fetching merge requests...")
        val query = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = fromDate,
            createdBefore = toDate
        )
        val allMergeRequests = mergeRequestRepository.getAll(projectId, query)
        L.info("Found ${allMergeRequests.size} merge requests")

        // Apply filter to exclude cherry-pick and release MRs from merged stats
        val mergeRequests = allMergeRequests.filterNot { mr ->
            mr.state == MergeRequest.State.MERGED && mrFilter.shouldExclude(mr)
        }
        L.info("After filtering: ${mergeRequests.size} merge requests")

        // Collect MR stats by author and approvals by reviewer
        val statsByUser = mutableMapOf<Long, UserStatsBuilder>()
        val mrApprovals = mutableMapOf<Long, MutableList<Long>>() // mrIid -> list of approver ids

        mergeRequests.forEach { mr ->
            // Skip stats for filtered users (bots)
            if (userFilter.shouldExclude(mr.author)) {
                return@forEach
            }

            // Author stats
            val authorId = mr.author.id
            val authorBuilder = statsByUser.getOrPut(authorId) { UserStatsBuilder(authorId) }
            when (mr.state) {
                MergeRequest.State.OPENED -> authorBuilder.opened++
                MergeRequest.State.MERGED -> authorBuilder.merged++
                MergeRequest.State.CLOSED -> authorBuilder.closed++
                else -> {}
            }

            // Track MR for approval processing
            mrApprovals[mr.iid] = mutableListOf()
        }

        // Get approvals for each MR (only merged ones have meaningful approvals)
        val mergedMRs = mergeRequests.filter { it.state == MergeRequest.State.MERGED }
        L.info("Processing ${mergedMRs.size} merged MRs in parallel...")

        // Thread-safe structures for parallel processing
        val mrThreadAuthors = ConcurrentHashMap<Long, MutableSet<Long>>()
        val mrThreadsReceived = ConcurrentHashMap<Long, MutableMap<Long, Long>>()
        // Dates of threads received on each MR - lets the MR author's THREADS_RECEIVED daily
        // breakdown attribute each thread to the day it was actually created, not the day the
        // MR itself was merged (needed for the quality_master monthly quest, see CalculateQuests.kt).
        val mrThreadDates = ConcurrentHashMap<Long, MutableList<LocalDate>>()
        val mrChangesCache = ConcurrentHashMap<Long, Long>()
        val smallMrThreshold = 50L

        L.info("Starting parallel API calls; aggregating results as they arrive...")

        // Process MRs in parallel with concurrency=4
        // Each MR makes 3 parallel API calls (changes, discussions, approvals)
        // 12 concurrent requests exceed the 10-permit cap, so the limiter binds at peak
        // (effective MR concurrency ~3.3, not 4); raising the per-MR concurrency above
        // this only fills the limiter's queue.

        // Aggregate each result on arrival instead of materialising the whole list first:
        // only the in-flight MRs and a small channel buffer hold results at any moment.
        mergedMRs.asFlow()
            .concurrentMapWithProgress(concurrency = 4, total = mergedMRs.size, logInterval = 50) { mr ->
                processMergeRequest(projectId, mr)
            }
            .collect { result ->
                // Process discussions
                val threadAuthorsForMr = mutableSetOf<Long>()
                val threadsReceivedCount = mutableMapOf<Long, Long>()

                result.discussions.forEach { discussion ->
                    // Skip individual notes (single comments, not threads)
                    if (discussion.individualNote) {
                        return@forEach
                    }

                    // Get the first note (thread starter)
                    val firstNote = discussion.notes.firstOrNull() ?: return@forEach

                    // Skip system notes and filtered users (bots)
                    if (firstNote.system || userFilter.shouldExclude(firstNote.author)) {
                        return@forEach
                    }

                    val threadAuthorId = firstNote.author.id
                    val threadDate = try {
                        LocalDateTime.parse(firstNote.createdAt, isoFormatter)
                    } catch (e: Exception) {
                        null
                    }

                    // Filter by date if specified
                    val inDateRange = when {
                        fromDate != null && toDate != null && threadDate != null -> {
                            val from = LocalDate.parse(fromDate)
                            val to = LocalDate.parse(toDate)
                            val threadLocalDate = threadDate.toLocalDate()
                            !threadLocalDate.isBefore(from) && !threadLocalDate.isAfter(to)
                        }
                        fromDate != null && threadDate != null -> {
                            val from = LocalDate.parse(fromDate)
                            !threadDate.toLocalDate().isBefore(from)
                        }
                        toDate != null && threadDate != null -> {
                            val to = LocalDate.parse(toDate)
                            !threadDate.toLocalDate().isAfter(to)
                        }
                        else -> true
                    }

                    if (inDateRange) {
                        threadAuthorsForMr.add(threadAuthorId)

                        // Track thread activity for the thread author
                        val threadAuthorBuilder = statsByUser.getOrPut(threadAuthorId) { UserStatsBuilder(threadAuthorId) }
                        synchronized(threadAuthorBuilder) {
                            threadAuthorBuilder.threads++
                        }

                        // Count all notes in this discussion as comments
                        discussion.notes.forEach { note ->
                            if (!note.system && !userFilter.shouldExclude(note.author)) {
                                val commenterBuilder = statsByUser.getOrPut(note.author.id) { UserStatsBuilder(note.author.id) }
                                synchronized(commenterBuilder) {
                                    commenterBuilder.comments++
                                    // Approximated with the thread's own date, not each note's own
                                    // createdAt: replies in a discussion usually land the same day,
                                    // and this keeps the per-day breakdown consistent with how
                                    // threads/threadsOnOthersMr are already attributed below.
                                    threadDate?.toLocalDate()?.let { date ->
                                        commenterBuilder.addActivityByType(date, ActivityType.COMMENT)
                                    }
                                }
                            }
                        }

                        // Track threads on others' MRs (for the thread author)
                        if (threadAuthorId != result.authorId) {
                            synchronized(threadAuthorBuilder) {
                                threadAuthorBuilder.threadsOnOthersMr++
                                threadDate?.toLocalDate()?.let { date ->
                                    threadAuthorBuilder.addActivityByType(date, ActivityType.THREADS_ON_OTHERS_MR)
                                }
                            }
                            threadsReceivedCount[threadAuthorId] = threadsReceivedCount.getOrDefault(threadAuthorId, 0L) + 1
                            threadDate?.toLocalDate()?.let { date ->
                                mrThreadDates.getOrPut(result.mrIid) { mutableListOf() }.let { dates ->
                                    synchronized(dates) { dates.add(date) }
                                }
                            }
                        }

                        // Track daily activity
                        threadDate?.toLocalDate()?.let { date ->
                            synchronized(threadAuthorBuilder) {
                                threadAuthorBuilder.dailyActivity[date] = threadAuthorBuilder.dailyActivity.getOrDefault(date, 0) + 1
                                threadAuthorBuilder.addActivityByType(date, ActivityType.THREAD_CREATED)
                                if (threadDate.hour >= LATE_NIGHT_HOUR_START || threadDate.hour < LATE_NIGHT_HOUR_END) {
                                    threadAuthorBuilder.lateNightActivityCount++
                                }
                            }
                        }
                    }
                }

                mrThreadAuthors[result.mrIid] = threadAuthorsForMr
                mrThreadsReceived[result.mrIid] = threadsReceivedCount

                // Process approvals
                result.approvalStatus?.approvedBy?.forEach { approver ->
                    mrApprovals[result.mrIid]?.add(approver.id)
                }

                // Track files changed and LOC for MR author (parsed from the diff summary)
                result.changes?.let { changes ->
                    val authorBuilder = statsByUser.getOrPut(result.authorId) { UserStatsBuilder(result.authorId) }

                    // Cache changes count for later use
                    changes.changesCount?.let { count ->
                        mrChangesCache[result.mrIid] = count
                        synchronized(authorBuilder) {
                            authorBuilder.filesChanged += count
                        }
                    }

                    // hasChangeEntries, not locAdded/locDeleted != 0: a non-empty changes list
                    // must still create the dailyLoc key when additions and deletions are both
                    // zero, and checking the sums would lose that case.
                    if (changes.hasChangeEntries) {
                        synchronized(authorBuilder) {
                            authorBuilder.locAdded += changes.locAdded
                            authorBuilder.locDeleted += changes.locDeleted
                            // Sampled by merge date so loc_champion (CalculateQuests.kt) can sum only the
                            // LOC merged inside its monthly window, instead of the whole-period total.
                            changes.mergedDate?.let { date ->
                                authorBuilder.dailyLoc[date] =
                                    authorBuilder.dailyLoc.getOrDefault(date, 0L) + changes.locAdded + changes.locDeleted
                            }
                        }
                    }
                }
            }

        L.info("Finished processing merged MRs")

        // Process approvals - only count if THIS author has threads in MR OR MR is small (changes <= 50)
        // Uses mrChangesCache populated during parallel processing (no additional API calls needed)
        mrApprovals.forEach { (mrIid, approverIds) ->
            val mr = mergeRequests.find { it.iid == mrIid } ?: return@forEach
            // Get changes count from cache (already populated during parallel MR processing)
            val changesCount = mrChangesCache[mrIid] ?: mr.changesCount ?: 0L
            val isSmallMr = changesCount in 1..smallMrThreshold
            val threadAuthors = mrThreadAuthors[mrIid] ?: emptySet()

            approverIds.forEach { approverId ->
                // Only count approval if:
                // 1. This approver has created threads on this MR, OR
                // 2. The MR is small (changes <= 50)
                val hasThreadsInMr = approverId in threadAuthors

                if (isSmallMr || hasThreadsInMr) {
                    val builder = statsByUser.getOrPut(approverId) { UserStatsBuilder(approverId) }
                    builder.approves++
                    // No per-approver approve timestamp exists in the GitLab API response used
                    // here (see td-017) - mr.updatedAt is an MR-level proxy, same approximation
                    // GetReviewLeaderboard.kt already makes with ApprovalStatus.updatedAt.
                    try {
                        val approveDate = LocalDateTime.parse(mr.updatedAt, isoFormatter).toLocalDate()
                        builder.addActivityByType(approveDate, ActivityType.APPROVE)
                    } catch (e: Exception) { }
                }
            }
        }

        // Track MR activity dates, lifetime, and threads received
        mergeRequests.forEach { mr ->
            val authorBuilder = statsByUser.getOrPut(mr.author.id) { UserStatsBuilder(mr.author.id) }

            // Track activity dates
            try {
                val createdDate = LocalDateTime.parse(mr.createdAt, isoFormatter).toLocalDate()
                authorBuilder.dailyActivity[createdDate] = authorBuilder.dailyActivity.getOrDefault(createdDate, 0) + 1
                authorBuilder.addActivityByType(createdDate, ActivityType.MR_OPENED)
            } catch (e: Exception) { }

            if (mr.mergedAt != null) {
                try {
                    val mergedDate = LocalDateTime.parse(mr.mergedAt, isoFormatter).toLocalDate()
                    authorBuilder.dailyActivity[mergedDate] = authorBuilder.dailyActivity.getOrDefault(mergedDate, 0) + 1
                    authorBuilder.addActivityByType(mergedDate, ActivityType.MR_MERGED)
                } catch (e: Exception) { }
            }

            // Track MR lifetime for merged MRs
            if (mr.state == MergeRequest.State.MERGED && mr.mergedAt != null) {
                try {
                    val created = LocalDateTime.parse(mr.createdAt, isoFormatter)
                    val merged = LocalDateTime.parse(mr.mergedAt, isoFormatter)
                    val lifetimeHours = Duration.between(created, merged).toHours()
                    if (lifetimeHours >= 0) {
                        authorBuilder.mrLifetimes.add(lifetimeHours)
                        // Sampled by merge date so speed_demon (CalculateQuests.kt) can average
                        // only the samples that fall inside its weekly window, instead of the
                        // whole-period average.
                        val mergedDate = merged.toLocalDate()
                        authorBuilder.datedMrLifetimeHours.getOrPut(mergedDate) { mutableListOf() }.add(lifetimeHours)
                    }
                } catch (e: Exception) { }
            }

            // Track threads received on this MR (for author)
            mrThreadsReceived[mr.iid]?.values?.sum()?.let { totalThreads ->
                authorBuilder.threadsReceivedOnMr += totalThreads
            }
            mrThreadDates[mr.iid]?.forEach { date ->
                authorBuilder.addActivityByType(date, ActivityType.THREADS_RECEIVED)
            }
        }

        return statsByUser.map { (userId, builder) ->
            val user = try {
                userRepository.getUser(userId)
            } catch (e: Exception) {
                User(id = userId, username = "unknown", name = "Unknown", state = "active", avatarUrl = "", webUrl = "")
            }
            UserFullStats(
                user = user,
                mrOpened = builder.opened.toLong(),
                mrMerged = builder.merged.toLong(),
                mrClosed = builder.closed.toLong(),
                threads = builder.threads.toLong(),
                threadsOnOthersMr = builder.threadsOnOthersMr.toLong(),
                threadsReceivedOnMr = builder.threadsReceivedOnMr,
                comments = builder.comments.toLong(),
                approves = builder.approves.toLong(),
                avgMrLifetimeHours = if (builder.mrLifetimes.isNotEmpty()) {
                    builder.mrLifetimes.average().roundToLong()
                } else 0L,
                filesChanged = builder.filesChanged,
                locAdded = builder.locAdded,
                locDeleted = builder.locDeleted,
                dailyActivity = builder.dailyActivity.toMap(),
                dailyActivityByType = builder.dailyActivityByType.mapValues { (_, byType) -> byType.toMap() },
                lateNightActivityCount = builder.lateNightActivityCount,
                dailyLoc = builder.dailyLoc.toMap(),
                dailyMrLifetimeHours = builder.datedMrLifetimeHours.mapValues { (_, hours) -> hours.toList() }
            )
        }
            .filterNot { userFilter.shouldExclude(it.user) }  // Exclude bots from final output
            // Username breaks ties so the order is reproducible: without it, people sharing
            // a score swap places between runs on identical data (10 of 38 shared a score
            // on real July data), which reads as a change that did not happen and makes
            // generated reports impossible to compare.
            .sortedWith(compareByDescending<UserFullStats> { it.score }.thenBy { it.user.username })
    }

    data class UserFullStats(
        val user: User,
        val mrOpened: Long,
        val mrMerged: Long,
        val mrClosed: Long,
        val threads: Long,              // Total threads created
        val threadsOnOthersMr: Long,    // Threads created on others' MRs
        val threadsReceivedOnMr: Long,  // Threads received on own MRs
        val comments: Long,             // Total comments (all notes in discussions)
        val approves: Long,
        val avgMrLifetimeHours: Long,
        val filesChanged: Long,         // Number of files changed
        val locAdded: Long,             // Lines added (from diff)
        val locDeleted: Long,           // Lines deleted (from diff)
        val dailyActivity: Map<LocalDate, Int>,
        // Same coverage as dailyActivity, broken down by activity kind - added for the
        // calendar tooltip (see GenerateUserStatsHtml.generateCalendar). dailyActivity itself
        // is left untouched: it has 20+ existing readers (StreakCalculator, Quest conditions,
        // CalculateDeveloperXP, ...) that must keep working unchanged.
        val dailyActivityByType: Map<LocalDate, Map<ActivityType, Int>> = emptyMap(),
        // Count of thread-creation timestamps falling in the night window (see
        // LATE_NIGHT_HOUR_START/END below) - backs the night_shift quest (model/Quest.kt).
        // Only threads carry a parsed timestamp in this use case (MR opened/merged dates are
        // tracked too, but re-deriving "late night" from them would count normal daytime work
        // pushed at end-of-day as "night activity"); this mirrors the same restriction already
        // applied to NIGHT_OWL in GetReviewLeaderboard.kt, which also only looks at review
        // activity, not MR creation/merge time.
        val lateNightActivityCount: Long = 0,
        // LOC merged, keyed by merge date - backs loc_champion's monthly window (dailyActivityByType
        // only holds Int counts, LOC needs a summable Long per day). Not read anywhere else.
        val dailyLoc: Map<LocalDate, Long> = emptyMap(),
        // MR lifetime samples (hours), keyed by merge date - backs speed_demon's weekly window,
        // which averages rather than sums, so a plain counter would not do.
        val dailyMrLifetimeHours: Map<LocalDate, List<Long>> = emptyMap()
    ) {
        val mrTotal: Long get() = mrOpened + mrMerged + mrClosed
        val locTotal: Long get() = locAdded + locDeleted

        // Quality: threads received per merged MR (lower = better code quality).
        // Normalized against mrMerged instead of LOC - LOC volume must not affect quality.
        // Formula: 100 - (threadsReceivedOnMr / mrMerged) / sensitivity * 100
        // XPConfig.QUALITY_THREADS_PER_MR_SENSITIVITY threads per MR = 0 points, 0 threads = 100 points.
        // With no merged MRs there's nothing to judge quality on, so the score is 0 (not 100).
        val qualityScore: Double get() {
            if (mrMerged == 0L) return 0.0
            val ratio = threadsReceivedOnMr.toDouble() / mrMerged.toDouble()
            return (100.0 - ratio / XPConfig.QUALITY_THREADS_PER_MR_SENSITIVITY * 100.0).coerceIn(0.0, 100.0)
        }

        // Score: merged MRs + threads + approves + quality bonus - lifetime penalty
        // Quality bonus: qualityScore / 10 (so 100% quality = +10, 50% = +5, etc.)
        // Penalty: for every 24 hours above 48, subtract 1 point
        private val lifetimePenalty: Long get() = maxOf(0, (avgMrLifetimeHours - 48) / 24)
        val qualityBonus: Long get() = (qualityScore / 10).toLong()
        val score: Long get() = mrMerged + threads + approves + qualityBonus - lifetimePenalty
    }

    private class UserStatsBuilder(val userId: Long) {
        var opened: Int = 0
        var merged: Int = 0
        var closed: Int = 0
        var threads: Int = 0
        var threadsOnOthersMr: Long = 0
        var threadsReceivedOnMr: Long = 0
        var comments: Int = 0
        var approves: Int = 0
        var filesChanged: Long = 0
        var locAdded: Long = 0
        var locDeleted: Long = 0
        val mrLifetimes: MutableList<Long> = mutableListOf()
        val dailyActivity: MutableMap<LocalDate, Int> = mutableMapOf()
        val dailyActivityByType: MutableMap<LocalDate, MutableMap<ActivityType, Int>> = mutableMapOf()
        var lateNightActivityCount: Long = 0
        val dailyLoc: MutableMap<LocalDate, Long> = mutableMapOf()
        val datedMrLifetimeHours: MutableMap<LocalDate, MutableList<Long>> = mutableMapOf()

        /** Not synchronized itself - callers must hold the same lock they use for [dailyActivity]. */
        fun addActivityByType(date: LocalDate, type: ActivityType) {
            val byType = dailyActivityByType.getOrPut(date) { mutableMapOf() }
            byType[type] = byType.getOrDefault(type, 0) + 1
        }
    }

    companion object {
        // Night window for the night_shift quest: 22:00 up to 05:59. Same bounds and same
        // caveat as GetReviewLeaderboard.kt's NIGHT_OWL badge (not shared - that constant is
        // private to a different class): the raw LocalDateTime.parse calls with isoFormatter here also drop the offset,
        // so these are UTC hours from the GitLab API response, not the developer's local time.
        private const val LATE_NIGHT_HOUR_START = 22
        private const val LATE_NIGHT_HOUR_END = 6
    }
}
