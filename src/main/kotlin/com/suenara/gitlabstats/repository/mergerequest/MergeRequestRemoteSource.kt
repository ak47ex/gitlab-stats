package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.*
import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.math.ceil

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
        val perPage = 50
        val coercedState = query.asString()
        val response = api.get("${baseUri(projectId)}?page=1&per_page=$perPage&$coercedState").execute()
        val total = response.paginationTotal

        val json = JsonFactory()

        fun readTo(destination: MutableList<MergeRequest>, response: GitlabApi.Response) {
            response.body().jsonArray.mapTo(destination) {
                L.info("Parsing... $it")
                json.decodeFromJsonElement(MergeRequest.serializer(), it.jsonObject)
            }
        }

        val mergeRequests = mutableListOf<MergeRequest>()
        readTo(mergeRequests, response)
        val pagesLeft = ceil(total / perPage.toDouble()).toInt()
        for (page in 2..pagesLeft) {
            api.get("${baseUri(projectId)}?page=$page&per_page=$perPage&$coercedState").execute().let { response ->
                readTo(mergeRequests, response)
            }
        }
        return mergeRequests
    }

    suspend fun getApprovesCount(projectId: Long, userId: Long): Long {
        return api.get("${baseUri(projectId)}?approved_by_ids[]=$userId&state=merged&per_page=1")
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
    }

    data class Query(
        val search: String? = null,
        val state: MergeRequest.State? = null,
        val authorId: Long? = null,
        val authorUsername: String? = null,
        val approvedById: Long? = null,
        val approved: Boolean? = null,
    ) {
        companion object {
            val ALL = Query()
        }
    }

    private fun baseUri(projectId: Long) = "projects/${projectId}/merge_requests"
    private val GitlabApi.Response.paginationTotal: Long
        get() = headers()[PaginationHeader.TOTAL]!!.first().toLong()
}