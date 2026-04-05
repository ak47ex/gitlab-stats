package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.Note
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.note.NoteRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository

class GetCommentsStats(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
    private val noteRepository: NoteRepository,
) {
    suspend operator fun invoke(
        projectName: String,
        fromDate: String? = null,
        toDate: String? = null,
        userIds: List<Long>? = null
    ): Collection<CommentStats> {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate, userIds)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null,
        userIds: List<Long>? = null
    ): Collection<CommentStats> {
        val mrQuery = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = fromDate,
            createdBefore = toDate
        )
        val mergeRequests = mergeRequestRepository.getAll(projectId, mrQuery)

        val commentsByUser = mutableMapOf<Long, MutableList<Note>>()

        mergeRequests.forEach { mr ->
            val notes = noteRepository.getMrNotes(projectId, mr.iid, NoteRepository.Query(
                createdAfter = fromDate,
                createdBefore = toDate
            ))
            notes.forEach { note ->
                if (userIds == null || note.author.id in userIds) {
                    commentsByUser.getOrPut(note.author.id) { mutableListOf() }.add(note)
                }
            }
        }

        return commentsByUser.map { (userId, comments) ->
            val user = userRepository.getUser(userId)
            CommentStats(
                user = user,
                commentsCount = comments.size.toLong()
            )
        }.sortedByDescending { it.commentsCount }
    }

    data class CommentStats(
        val user: User,
        val commentsCount: Long
    )
}
