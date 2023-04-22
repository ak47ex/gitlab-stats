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

    suspend fun getAllFromAuthor(projectId: Long, authorId: Long): List<MergeRequest> {
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                authorId = authorId, state = MergeRequest.State.OPENED
            )
        )
    }

    suspend fun getApprovalStatus(projectId: Long, mergeRequestId: Long): ApprovalStatus {
        return remoteSource.getApprovalStatus(projectId, mergeRequestId)
    }

    suspend fun getApprovesCount(projectId: Long, userId: Long): Long {
        return remoteSource.getApprovesCount(projectId, userId)
    }
}