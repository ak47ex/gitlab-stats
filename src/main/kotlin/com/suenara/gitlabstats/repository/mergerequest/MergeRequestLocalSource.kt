package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.storage.*
import io.objectbox.Box
import io.objectbox.kotlin.boxFor
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Local source for cached merge request data.
 * Merged MRs are cached permanently (immutable after merge).
 * Opened MRs have a TTL-based cache.
 */
class MergeRequestLocalSource private constructor(
    private val mrStore: Box<MergeRequestData>,
    private val discussionStore: Box<MrDiscussionData>,
    private val approvalStore: Box<MrApprovalData>
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME

    // TTL for opened MRs: 1 hour
    private val openedMrTtlMs = 60 * 60 * 1000L

    /**
     * Get cached MR data by GitLab MR id.
     * Returns null if not cached or expired (for opened MRs).
     */
    fun getByGitLabId(mrId: Long): MergeRequestData? {
        return mrStore.query(MergeRequestData_.id.equal(mrId))
            .build()
            .findUnique()
            ?.takeIf { isValid(it) }
    }

    /**
     * Get cached MR by project and iid.
     */
    fun getByProjectAndIid(projectId: Long, iid: Long): MergeRequestData? {
        return mrStore.query(
            MergeRequestData_.projectId.equal(projectId).and(MergeRequestData_.iid.equal(iid))
        )
            .build()
            .findUnique()
            ?.takeIf { isValid(it) }
    }

    /**
     * Get all cached MRs for a project with given state.
     */
    fun getAllByProjectAndState(projectId: Long, state: MergeRequest.State): List<MergeRequestData> {
        return mrStore.query(
            MergeRequestData_.projectId.equal(projectId)
                .and(MergeRequestData_.state.equal(state.name.lowercase()))
        )
            .build()
            .find()
            .filter { isValid(it) }
    }

    /**
     * Check if cached data is still valid.
     * Merged MRs: always valid (immutable)
     * Opened MRs: valid within TTL
     */
    private fun isValid(data: MergeRequestData): Boolean {
        return when (data.state) {
            "merged" -> true  // Merged MRs never change
            "closed" -> true  // Closed MRs don't change either
            "opened" -> {
                val now = System.currentTimeMillis()
                now - data.cachedAt < openedMrTtlMs
            }
            else -> false
        }
    }

    /**
     * Cache MR data from model.
     */
    fun put(mr: MergeRequest, locAdded: Long = 0, locDeleted: Long = 0) {
        val now = System.currentTimeMillis()
        val data = MergeRequestData(
            id = mr.id,
            projectId = mr.projectId,
            iid = mr.iid,
            authorId = mr.author.id,
            state = mr.state.name.lowercase(),
            mergedAt = mr.mergedAt?.let { parseTimestamp(it) },
            createdAt = parseTimestamp(mr.createdAt) ?: now,
            updatedAt = parseTimestamp(mr.updatedAt) ?: now,
            title = mr.title,
            changesCount = mr.changesCount ?: 0L,
            cachedAt = now,
            locAdded = locAdded,
            locDeleted = locDeleted
        )
        mrStore.put(data)
    }

    /**
     * Cache multiple MRs at once.
     */
    fun putAll(mrs: List<MergeRequestData>) {
        mrStore.put(mrs)
    }

    /**
     * Get cached discussions for an MR.
     */
    fun getDiscussions(mrId: Long): List<MrDiscussionData> {
        return discussionStore.query(MrDiscussionData_.mrId.equal(mrId))
            .build()
            .find()
    }

    /**
     * Cache discussion data.
     */
    fun putDiscussions(discussions: List<MrDiscussionData>) {
        discussionStore.put(discussions)
    }

    /**
     * Get cached approvals for an MR.
     */
    fun getApprovals(mrId: Long): List<MrApprovalData> {
        return approvalStore.query(MrApprovalData_.mrId.equal(mrId))
            .build()
            .find()
    }

    /**
     * Cache approval data.
     */
    fun putApprovals(approvals: List<MrApprovalData>) {
        approvalStore.put(approvals)
    }

    /**
     * Check if MR is cached.
     */
    fun hasCached(mrId: Long): Boolean {
        return getByGitLabId(mrId) != null
    }

    /**
     * Clear all cached data (for testing/maintenance).
     */
    fun clearAll() {
        mrStore.removeAll()
        discussionStore.removeAll()
        approvalStore.removeAll()
    }

    private fun parseTimestamp(isoString: String): Long? {
        return try {
            LocalDateTime.parse(isoString, isoFormatter)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        fun create(): MergeRequestLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return MergeRequestLocalSource(
                mrStore = store.boxFor(),
                discussionStore = store.boxFor(),
                approvalStore = store.boxFor()
            )
        }
    }
}
