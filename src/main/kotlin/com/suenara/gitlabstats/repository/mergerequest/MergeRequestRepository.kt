package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest

class MergeRequestRepository(
    private val remoteSource: MergeRequestRemoteSource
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


    suspend fun getApprovalStatus(projectId: Long, mergeRequestId: Long): ApprovalStatus {
        return remoteSource.getApprovalStatus(projectId, mergeRequestId)
    }

    suspend fun getApprovesCount(projectId: Long, userId: Long): Long {
        return remoteSource.getApprovesCount(projectId, userId)
    }
}