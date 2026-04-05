package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository

class GetMrStatsByAuthor(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
) {
    suspend operator fun invoke(
        projectName: String,
        fromDate: String? = null,
        toDate: String? = null,
        userIds: List<Long>? = null
    ): Collection<MrAuthorStats> {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate, userIds)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null,
        userIds: List<Long>? = null
    ): Collection<MrAuthorStats> {
        val query = MergeRequestRemoteSource.Query(
            state = MergeRequest.State.ALL,
            createdAfter = fromDate,
            createdBefore = toDate
        )
        val mergeRequests = mergeRequestRepository.getAll(projectId, query)

        val statsByAuthor = mutableMapOf<Long, MrAuthorStatsBuilder>()

        mergeRequests.forEach { mr ->
            val authorId = mr.author.id
            if (userIds == null || authorId in userIds) {
                val builder = statsByAuthor.getOrPut(authorId) { MrAuthorStatsBuilder(authorId) }
                when (mr.state) {
                    MergeRequest.State.OPENED -> builder.opened++
                    MergeRequest.State.MERGED -> builder.merged++
                    MergeRequest.State.CLOSED -> builder.closed++
                    else -> {}
                }
            }
        }

        return statsByAuthor.map { (_, builder) ->
            val user = userRepository.getUser(builder.authorId)
            MrAuthorStats(
                user = user,
                opened = builder.opened.toLong(),
                merged = builder.merged.toLong(),
                closed = builder.closed.toLong(),
                total = (builder.opened + builder.merged + builder.closed).toLong()
            )
        }.sortedByDescending { it.total }
    }

    data class MrAuthorStats(
        val user: User,
        val opened: Long,
        val merged: Long,
        val closed: Long,
        val total: Long
    )

    private class MrAuthorStatsBuilder(val authorId: Long) {
        var opened: Int = 0
        var merged: Int = 0
        var closed: Int = 0
    }
}
