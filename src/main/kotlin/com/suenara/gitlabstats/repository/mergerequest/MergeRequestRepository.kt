package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest

class MergeRequestRepository(
    val remoteSource: MergeRequestRemoteSource,
    val localSource: MergeRequestLocalSource? = null
) {

    suspend fun getAll(projectId: Long): List<MergeRequest> {
        return remoteSource.getAll(projectId)
    }

    suspend fun getAllWithState(projectId: Long, state: MergeRequest.State): List<MergeRequest> {
        return remoteSource.getAll(projectId, MergeRequestRemoteSource.Query(state = state))
    }

    suspend fun find(projectId: Long, query: String): List<MergeRequest> {
        return remoteSource.find(projectId, query)
    }

    suspend fun getAllOpenedFromAuthor(projectId: Long, authorId: Long): List<MergeRequest> {
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                authorId = authorId, state = MergeRequest.State.OPENED
            )
        )
    }

    suspend fun getAllMergedFromAuthor(projectId: Long, authorId: Long): List<MergeRequest> {
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                authorId = authorId, state = MergeRequest.State.MERGED
            )
        )
    }


    suspend fun getAllMerged(projectId: Long): List<MergeRequest> {
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                state = MergeRequest.State.MERGED
            )
        )
    }

    suspend fun getAllMerged(projectId: Long, page: Int, perPage: Int): List<MergeRequest> {
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                state = MergeRequest.State.MERGED,
                orderBy = MergeRequestRemoteSource.Query.OrderBy.MERGED_AT,
                ascendingSort = false,
            ),
            page = page,
            perPage = perPage
        )
    }

    /**
     * Get MR with changes, using cache for merged MRs.
     * Merged MRs are immutable and cached permanently.
     */
    suspend fun getWithChanges(projectId: Long, iid: Long): MergeRequest {
        // For now, always fetch from remote
        // Cache is used via cacheMr() after fetching
        return remoteSource.getWithChanges(projectId, iid)
    }

    suspend fun getApprovalStatus(projectId: Long, mergeRequestId: Long): ApprovalStatus {
        return remoteSource.getApprovalStatus(projectId, mergeRequestId)
    }

    suspend fun getApprovesCount(projectId: Long, userId: Long): Long {
        return remoteSource.getApprovesCount(projectId, userId)
    }

    /**
     * Cache MR data after fetching from remote.
     * Call this after fetching MR with changes.
     */
    fun cacheMr(mr: MergeRequest, locAdded: Long = 0, locDeleted: Long = 0) {
        localSource?.put(mr, locAdded, locDeleted)
    }
}
