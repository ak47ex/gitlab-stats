package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.asyncMap
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import java.util.*

class GetReviewersInfo(
    private val userRepository: UserRepository,
    private val mergeRequestRepository: MergeRequestRepository,
) {

    suspend fun invoke(projectId: Long, vararg userIds: Long): List<ReviewerInfo> {
        val members = userIds.toList().asyncMap { userRepository.getUser(it) }

        val priorityQueue = PriorityQueue<ReviewerInfo>(members.size) { a, b ->
            a.approved.compareTo(b.approved) * -1
        }
        members.asyncMap { user ->
            val count = mergeRequestRepository.getApprovesCount(projectId, user.id)
            ReviewerInfo(count, user)
        }.forEach {
            priorityQueue.add(it)
        }

        return buildList {
            while (priorityQueue.isNotEmpty()) {
                add(priorityQueue.poll())
            }
        }
    }

    suspend operator fun invoke(projectId: Long): Collection<ReviewerInfo> {
        val members = userRepository.getProjectMembers(projectId)

        val priorityQueue = PriorityQueue<ReviewerInfo>(members.size) { a, b ->
            a.approved.compareTo(b.approved) * -1
        }
        members.asyncMap { user ->
            val count = mergeRequestRepository.getApprovesCount(projectId, user.id)
            ReviewerInfo(count, user)
        }.forEach {
            priorityQueue.add(it)
        }

        return buildList {
            while (priorityQueue.isNotEmpty()) {
                add(priorityQueue.poll())
            }
        }
    }

    data class ReviewerInfo(val approved: Long, val user: User)

}