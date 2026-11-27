@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.executeFor
import com.suenara.gitlabstats.util.pagination
import com.suenara.gitlabstats.util.paginationTotalOrNull
import com.suenara.gitlabstats.util.queryList
import java.io.IOException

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

    suspend fun getWithChanges(projectId: Long, iid: Long): MergeRequest {
        return api.getMrChanges(projectId, iid).executeFor<MergeRequest>()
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
        val response = api.get("${baseUri(projectId)}?approved_by_ids[]=$userId&state=${state.name.lowercase()}&per_page=1")
            .execute()
        // A non-200 here only comes from a permanent failure: GitlabApi retries 429/5xx and
        // throws when they are exhausted. Such a response carries no x-total header, so
        // treating it as zero would silently zero the reviewer leaderboard - fail loudly.
        if (response.code != 200) {
            L.error("Approvals count request failed with HTTP ${response.code} for project=$projectId user=$userId")
            throw IOException("Approvals count request failed with HTTP ${response.code}")
        }
        return response.paginationTotalOrNull ?: 0L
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
        createdAfter?.let { append("&created_after=$it") }
        createdBefore?.let { append("&created_before=$it") }
        mergedAfter?.let { append("&merged_after=$it") }
        mergedBefore?.let { append("&merged_before=$it") }
        updatedAfter?.let { append("&updated_after=$it") }
    }

    data class Query(
        val search: String? = null,
        val state: MergeRequest.State? = null,
        val authorId: Long? = null,
        val authorUsername: String? = null,
        val approvedById: Long? = null,
        val approved: Boolean? = null,
        val orderBy: OrderBy? = null,
        val ascendingSort: Boolean? = null,
        val createdAfter: String? = null,
        val createdBefore: String? = null,
        val mergedAfter: String? = null,
        val mergedBefore: String? = null,
        val updatedAfter: String? = null,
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