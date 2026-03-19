package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.note.NoteRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * Collects comprehensive user statistics including:
 * - MR stats (opened/merged/closed)
 * - Comments count (given and received on own MRs)
 * - Approves count (only counted if author has comments in this MR OR changes <= 50 lines)
 * - Average MR lifetime (from creation to merge)
 * - Changed LOC (additions + deletions across all MRs)
 */
class GetFullUserStats(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRemoteSource,
    private val noteRepository: NoteRepository,
    private val mrFilter: MrFilter = DefaultMrFilter()
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME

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
        val query = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = fromDate,
            createdBefore = toDate
        )
        val allMergeRequests = mergeRequestRepository.getAll(projectId, query)

        // Apply filter to exclude cherry-pick and release MRs from merged stats
        val mergeRequests = allMergeRequests.filterNot { mr ->
            mr.state == MergeRequest.State.MERGED && mrFilter.shouldExclude(mr)
        }

        // Collect MR stats by author and approvals by reviewer
        val statsByUser = mutableMapOf<Long, UserStatsBuilder>()
        val mrApprovals = mutableMapOf<Long, MutableList<Long>>() // mrIid -> list of approver ids

        mergeRequests.forEach { mr ->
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

        // Get comments for each MR and approvals
        // mrIid -> list of (userId, date) - who commented on this MR
        val mrCommentsByUser = mutableMapOf<Long, MutableSet<Long>>() // mrIid -> set of commenter user ids
        val mrOwnerComments = mutableMapOf<Long, MutableMap<Long, Long>>() // mrIid -> (userId -> count) for owner's MR
        val smallMrThreshold = 50L

        mergedMRs.forEach { mr ->
            // Get MR with changes count
            var mrWithChanges: MergeRequest? = null
            try {
                mrWithChanges = mergeRequestRepository.getWithChanges(projectId, mr.iid)
            } catch (e: Exception) {
                // Changes may not be available
            }

            val notes = noteRepository.getMrNotes(projectId, mr.iid, NoteRepository.Query())
            val commentersForMr = mutableSetOf<Long>()
            val ownerCommentCounts = mutableMapOf<Long, Long>()

            notes.forEach { note ->
                val noteDate = try {
                    LocalDateTime.parse(note.createdAt, isoFormatter)
                } catch (e: Exception) {
                    null
                }

                // Filter by date if specified
                val inDateRange = when {
                    fromDate != null && toDate != null && noteDate != null -> {
                        val from = LocalDate.parse(fromDate)
                        val to = LocalDate.parse(toDate)
                        val noteLocalDate = noteDate.toLocalDate()
                        !noteLocalDate.isBefore(from) && !noteLocalDate.isAfter(to)
                    }
                    fromDate != null && noteDate != null -> {
                        val from = LocalDate.parse(fromDate)
                        !noteDate.toLocalDate().isBefore(from)
                    }
                    toDate != null && noteDate != null -> {
                        val to = LocalDate.parse(toDate)
                        !noteDate.toLocalDate().isAfter(to)
                    }
                    else -> true
                }

                if (inDateRange) {
                    commentersForMr.add(note.author.id)

                    // Track comment activity
                    val commenterBuilder = statsByUser.getOrPut(note.author.id) { UserStatsBuilder(note.author.id) }
                    commenterBuilder.comments++

                    // Track comments on MR owner's MRs (for the commenter)
                    // This counts comments made BY this user ON someone else's MR
                    if (note.author.id != mr.author.id) {
                        commenterBuilder.commentsOnOthersMr++
                    }

                    // Track comments received on own MR (for the MR author)
                    if (note.author.id != mr.author.id) {
                        ownerCommentCounts[note.author.id] = ownerCommentCounts.getOrDefault(note.author.id, 0L) + 1
                    }

                    // Track daily activity
                    noteDate?.toLocalDate()?.let { date ->
                        commenterBuilder.dailyActivity[date] = commenterBuilder.dailyActivity.getOrDefault(date, 0) + 1
                    }
                }
            }

            mrCommentsByUser[mr.iid] = commentersForMr
            mrOwnerComments[mr.iid] = ownerCommentCounts

            // Get approvals for this MR
            try {
                val approvalStatus = mergeRequestRepository.getApprovalStatus(projectId, mr.iid)
                approvalStatus.approvedBy.forEach { approver ->
                    mrApprovals[mr.iid]?.add(approver.id)
                }
            } catch (e: Exception) {
                // Approval status may not be available for some MRs
            }

            // Track changed LOC for MR author
            mrWithChanges?.let { mrChanges ->
                val authorBuilder = statsByUser.getOrPut(mr.author.id) { UserStatsBuilder(mr.author.id) }
                mrChanges.changesCount?.let { changes ->
                    authorBuilder.changedLoc += changes
                }
                // Try to get additions/deletions if available
                // Note: GitLab API may not provide this directly, changesCount is total
            }
        }

        // Process approvals - only count if THIS author has comments in MR OR MR is small (changes <= 50)
        // Store MR changes for lookup
        val mrChangesCache = mutableMapOf<Long, Long>()

        mrApprovals.forEach { (mrIid, approverIds) ->
            val mr = mergeRequests.find { it.iid == mrIid } ?: return@forEach
            // Get changes count - try cache first, then MR object
            val changesCount = mrChangesCache.getOrPut(mrIid) {
                mr.changesCount ?: try {
                    mergeRequestRepository.getWithChanges(projectId, mrIid).changesCount ?: 0L
                } catch (e: Exception) {
                    0L
                }
            }
            val isSmallMr = changesCount in 1..smallMrThreshold
            val commenters = mrCommentsByUser[mrIid] ?: emptySet()

            approverIds.forEach { approverId ->
                // Only count approval if:
                // 1. This approver has commented on this MR, OR
                // 2. The MR is small (changes <= 50)
                val hasCommentedInMr = approverId in commenters

                if (isSmallMr || hasCommentedInMr) {
                    val builder = statsByUser.getOrPut(approverId) { UserStatsBuilder(approverId) }
                    builder.approves++
                }
            }
        }

        // Track MR activity dates, lifetime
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

            // Track comments received on this MR (for author)
            mrOwnerComments[mr.iid]?.values?.sum()?.let { totalComments ->
                authorBuilder.commentsReceivedOnMr += totalComments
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
                comments = builder.comments.toLong(),
                commentsOnOthersMr = builder.commentsOnOthersMr.toLong(),
                commentsReceivedOnMr = builder.commentsReceivedOnMr,
                approves = builder.approves.toLong(),
                avgMrLifetimeHours = if (builder.mrLifetimes.isNotEmpty()) {
                    builder.mrLifetimes.average().roundToLong()
                } else 0L,
                changedLoc = builder.changedLoc,
                dailyActivity = builder.dailyActivity.toMap()
            )
        }.sortedByDescending { it.score }
    }

    data class UserFullStats(
        val user: User,
        val mrOpened: Long,
        val mrMerged: Long,
        val mrClosed: Long,
        val comments: Long,
        val commentsOnOthersMr: Long,
        val commentsReceivedOnMr: Long,
        val approves: Long,
        val avgMrLifetimeHours: Long,
        val changedLoc: Long,
        val dailyActivity: Map<LocalDate, Int>
    ) {
        val mrTotal: Long get() = mrOpened + mrMerged + mrClosed
        // Score: merged MRs + comments + approves - commentsReceivedOnMr (penalty) - lifetime penalty
        // Penalty: for every 24 hours above 48, subtract 1 point
        // Also penalize for many comments on own MRs (indicates code quality issues)
        private val lifetimePenalty: Long get() = maxOf(0, (avgMrLifetimeHours - 48) / 24)
        val score: Long get() = mrMerged + comments + approves - lifetimePenalty - (commentsReceivedOnMr / 10)
    }

    private class UserStatsBuilder(val userId: Long) {
        var opened: Int = 0
        var merged: Int = 0
        var closed: Int = 0
        var comments: Int = 0
        var commentsOnOthersMr: Long = 0
        var commentsReceivedOnMr: Long = 0
        var approves: Int = 0
        var changedLoc: Long = 0
        val mrLifetimes: MutableList<Long> = mutableListOf()
        val dailyActivity: MutableMap<LocalDate, Int> = mutableMapOf()
    }
}
