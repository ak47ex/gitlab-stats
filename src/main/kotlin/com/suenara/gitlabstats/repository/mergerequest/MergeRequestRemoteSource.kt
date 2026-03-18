@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.executeFor
import com.suenara.gitlabstats.util.pagination
import com.suenara.gitlabstats.util.paginationTotal
import com.suenara.gitlabstats.util.queryList

class MergeRequestRemoteSource(
    private val api: GitlabApi,
) {

    suspend fun getAll(projectId: Long): List<MergeRequest> = getAll(projectId, Query.ALL)

    suspend fun getById(projectId: Long, mergeRequestId: Long): MergeRequest {
        return api.get("${baseUri(projectId)}/$mergeRequestId").executeFor<MergeRequest>()
    }

    suspend fun find(projectId: Long, query: String): List<MergeRequest> = getAll(projectId, Query(search = query))

    suspend fun getApprovalStatus(projectId: Long, iid: Long): ApprovalStatus {
        return api.get("${baseUri(projectId)}/$iid/approvals").executeFor<ApprovalStatus>()
    }

    suspend fun getAll(projectId: Long, query: Query): List<MergeRequest> {
        val coercedState = query.asString()
        return pagination { page, perPage ->
            api.get("${baseUri(projectId)}?page=$page&per_page=$perPage&$coercedState")
        }
    }


    suspend fun getAll(projectId: Long, query: Query, page: Int, perPage: Int): List<MergeRequest> {
        val coercedState = query.asString()
        return api.get("${baseUri(projectId)}?page=$page&per_page=$perPage&$coercedState").queryList()
    }

    suspend fun getApprovesCount(
        projectId: Long,
        userId: Long,
        state: MergeRequest.State = MergeRequest.State.MERGED
    ): Long {
        return api.get("${baseUri(projectId)}?approved_by_ids[]=$userId&state=${state.name.lowercase()}&per_page=1")
            .execute().paginationTotal
    }

    private fun Query.asString() = buildString {
        append("state=")
        if (state != null) {
            append(state.name.lowercase())
        } else {
            append("all")
        }
        search?.let { "&search=$it" }
        authorId?.let { append("&author_id=$it") }
        authorUsername?.let { append("&author_username=$it") }
        approvedById?.let { append("&approved_by_ids[]=$it") }
        approved?.let { append("&approved=${if (it) "yes" else "no"}") }
        orderBy?.let { append("&order=${it.attribute}")}
        ascendingSort?.let { append("&sort=${if (it) "asc" else "desc"}") }
    }

    data class Query(
        val search: String? = null,
        val state: MergeRequest.State? = null,
        val authorId: Long? = null,
        val authorUsername: String? = null,
        val approvedById: Long? = null,
        val approved: Boolean? = null,
        val orderBy: OrderBy? = null,
        val ascendingSort: Boolean? = null
    ) {

        enum class OrderBy(val attribute: String) {
            MERGED_AT("merged_at"), CREATED_AT("created_at"), UPDATED_AT("updated_at"), TITLE("title")
        }
        companion object {
            val ALL = Query()
        }
    }

    private fun baseUri(projectId: Long) = "projects/${projectId}/merge_requests"
}