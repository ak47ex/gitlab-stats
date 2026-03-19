package com.suenara.gitlabstats.repository.note

import com.suenara.gitlabstats.model.Note

class NoteRepository(
    private val remoteSource: NoteRemoteSource,
) {
    suspend fun getMrNotes(projectId: Long, mergeRequestIid: Long): List<Note> {
        return remoteSource.getMrNotes(projectId, mergeRequestIid)
    }

    suspend fun getMrNotes(projectId: Long, mergeRequestIid: Long, query: Query): List<Note> {
        val allNotes = remoteSource.getMrNotes(projectId, mergeRequestIid)
        return allNotes.filter { note ->
            val matchesAuthor = query.authorId == null || note.author.id == query.authorId
            val matchesCreatedAfter = query.createdAfter == null || note.createdAt >= query.createdAfter
            val matchesCreatedBefore = query.createdBefore == null || note.createdAt <= query.createdBefore
            matchesAuthor && matchesCreatedAfter && matchesCreatedBefore && !note.system
        }
    }

    data class Query(
        val authorId: Long? = null,
        val createdAfter: String? = null,
        val createdBefore: String? = null,
    ) {
        companion object {
            val ALL = Query()
        }
    }
}
