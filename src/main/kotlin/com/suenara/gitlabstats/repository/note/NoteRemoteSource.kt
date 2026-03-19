@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.note

import com.suenara.gitlabstats.model.Note
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.util.pagination
import com.suenara.gitlabstats.util.queryList

class NoteRemoteSource(
    private val api: GitlabApi,
) {
    suspend fun getMrNotes(projectId: Long, mergeRequestIid: Long): List<Note> {
        return pagination { page, perPage ->
            api.getMrNotes(projectId, mergeRequestIid, page, perPage)
        }
    }

    suspend fun getMrNotes(projectId: Long, mergeRequestIid: Long, query: Query): List<Note> {
        return getMrNotes(projectId, mergeRequestIid, query, 1, 100)
    }

    suspend fun getMrNotes(projectId: Long, mergeRequestIid: Long, query: Query, page: Int, perPage: Int): List<Note> {
        return api.getMrNotes(projectId, mergeRequestIid, page, perPage).queryList()
    }

    data class Query(
        val createdAfter: String? = null,
        val createdBefore: String? = null,
        val authorId: Long? = null,
    ) {
        companion object {
            val ALL = Query()
        }
    }
}
