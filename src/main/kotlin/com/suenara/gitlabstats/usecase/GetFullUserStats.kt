package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.discussion.DiscussionRepository
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.concurrentMapWithProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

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
        val mrWithChanges: MergeRequest?,
        val discussions: List<com.suenara.gitlabstats.model.Discussion>,
        val approvalStatus: com.suenara.gitlabstats.model.ApprovalStatus?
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

        // Wait for all requests to complete
        MrProcessingResult(
            mrIid = mr.iid,
            authorId = mr.author.id,
            mrWithChanges = changesDeferred.await(),
            discussions = discussionsDeferred.await(),
            approvalStatus = approvalsDeferred.await()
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
        val mrChangesCache = ConcurrentHashMap<Long, Long>()
        val smallMrThreshold = 50L

        // Process MRs in parallel with concurrency=4
        // Each MR makes 3 parallel API calls (changes, discussions, approvals)
        // With rate limit of 10 req/sec, 4 MRs = 12 requests (slightly above limit but OK with latency)
        val results = mergedMRs.asFlow()
            .concurrentMapWithProgress(concurrency = 4, total = mergedMRs.size, logInterval = 50) { mr ->
                processMergeRequest(projectId, mr)
            }
            .toList()

        L.info("Finished parallel API calls, aggregating results...")

        // Aggregate results
        results.forEach { result ->
            val mr = mergedMRs.find { it.iid == result.mrIid } ?: return@forEach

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
                            }
                        }
                    }

                    // Track threads on others' MRs (for the thread author)
                    if (threadAuthorId != mr.author.id) {
                        synchronized(threadAuthorBuilder) {
                            threadAuthorBuilder.threadsOnOthersMr++
                        }
                        threadsReceivedCount[threadAuthorId] = threadsReceivedCount.getOrDefault(threadAuthorId, 0L) + 1
                    }

                    // Track daily activity
                    threadDate?.toLocalDate()?.let { date ->
                        synchronized(threadAuthorBuilder) {
                            threadAuthorBuilder.dailyActivity[date] = threadAuthorBuilder.dailyActivity.getOrDefault(date, 0) + 1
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

            // Track files changed and LOC for MR author (parse from diff)
            result.mrWithChanges?.let { mrChanges ->
                val authorBuilder = statsByUser.getOrPut(result.authorId) { UserStatsBuilder(result.authorId) }

                // Cache changes count for later use
                mrChanges.changesCount?.let { changes ->
                    mrChangesCache[result.mrIid] = changes
                    synchronized(authorBuilder) {
                        authorBuilder.filesChanged += changes
                    }
                }

                // Parse LOC from diff
                mrChanges.changes?.forEach { change ->
                    val (additions, deletions) = change.countLines()
                    synchronized(authorBuilder) {
                        authorBuilder.locAdded += additions
                        authorBuilder.locDeleted += deletions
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
            } catch (e: Exception) { }

            if (mr.mergedAt != null) {
                try {
                    val mergedDate = LocalDateTime.parse(mr.mergedAt, isoFormatter).toLocalDate()
                    authorBuilder.dailyActivity[mergedDate] = authorBuilder.dailyActivity.getOrDefault(mergedDate, 0) + 1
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
                    }
                } catch (e: Exception) { }
            }

            // Track threads received on this MR (for author)
            mrThreadsReceived[mr.iid]?.values?.sum()?.let { totalThreads ->
                authorBuilder.threadsReceivedOnMr += totalThreads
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
                dailyActivity = builder.dailyActivity.toMap()
            )
        }
            .filterNot { userFilter.shouldExclude(it.user) }  // Exclude bots from final output
            .sortedByDescending { it.score }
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
        val dailyActivity: Map<LocalDate, Int>
    ) {
        val mrTotal: Long get() = mrOpened + mrMerged + mrClosed
        val locTotal: Long get() = locAdded + locDeleted

        // Quality: ratio of LOC to threads received (higher = better code quality)
        // Formula: 100 - (threadsReceived * sensitivity / locTotal * 100)
        // Sensitivity 10 means: 1 thread per 10 LOC = 0% quality
        // Sensitivity 50 means: 1 thread per 50 LOC = 0% quality (more forgiving)
        // Using sensitivity 30 as baseline
        val qualityScore: Double get() {
            if (locTotal == 0L) return if (threadsReceivedOnMr == 0L) 100.0 else 0.0
            if (threadsReceivedOnMr == 0L) return 100.0
            val sensitivity = 30.0 // 1 thread per 30 LOC = 0% quality
            val ratio = threadsReceivedOnMr.toDouble() * sensitivity / locTotal.toDouble()
            return (100.0 - ratio * 100.0).coerceIn(0.0, 100.0)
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
    }
}
