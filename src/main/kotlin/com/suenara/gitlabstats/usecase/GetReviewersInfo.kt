package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.concurrentMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toCollection
import java.util.*

class GetReviewersInfo(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val mergeRequestRepository: MergeRequestRepository,
) {

    suspend operator fun invoke(projectName: String, vararg userNames: String): Collection<ReviewerInfo> {
        if (userNames.isEmpty()) {
            return emptyList()
        }
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, *userNames)
    }

    suspend operator fun invoke(projectId: Long, vararg userNames: String): Collection<ReviewerInfo> {
        if (userNames.isEmpty()) {
            return emptyList()
        }
        val flow = userNames.asFlow().concurrentMap { userRepository.find(it).first() }
        return invoke(projectId, userNames.size, flow)
    }


    suspend operator fun invoke(projectName: String, vararg userIds: Long): Collection<ReviewerInfo> {
        if (userIds.isEmpty()) {
            return emptyList()
        }

        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, *userIds)
    }

    suspend operator fun invoke(projectId: Long, vararg userIds: Long): Collection<ReviewerInfo> {
        if (userIds.isEmpty()) {
            return emptyList()
        }

        val flow = userIds.asFlow().concurrentMap { userRepository.getUser(it) }
        return invoke(projectId, userIds.size, flow)
    }

    private suspend operator fun invoke(projectId: Long, usersCount: Int, users: Flow<User>): Collection<ReviewerInfo> {
        val priorityQueue = createQueue(usersCount)
        users.concurrentMap { user: User ->
            val count = mergeRequestRepository.getApprovesCount(projectId, user.id)
            ReviewerInfo(count, user)
        }
            .toCollection(priorityQueue)

        return buildList {
            while (priorityQueue.isNotEmpty()) {
                add(priorityQueue.poll())
            }
        }
    }

    suspend operator fun invoke(projectId: Long, onlyMembers: Boolean = true): Collection<ReviewerInfo> {
        val members = if (onlyMembers) {
            userRepository.getProjectMembers(projectId)
        } else {
            userRepository.getAll()
        }

        val priorityQueue = createQueue(members.size)
        members.asFlow().concurrentMap { user ->
            val count = mergeRequestRepository.getApprovesCount(projectId, user.id)
            ReviewerInfo(count, user)
        }.toCollection(priorityQueue)

        return buildList {
            while (priorityQueue.isNotEmpty()) {
                add(priorityQueue.poll())
            }
        }
    }

    private fun createQueue(initialSize: Int): Queue<ReviewerInfo> = PriorityQueue(initialSize, reviewerInfoComparator)

    data class ReviewerInfo(val approved: Long, val user: User)

    companion object {
        val reviewerInfoComparator = Comparator<ReviewerInfo> { a, b ->
            val comparison = b.approved.compareTo(a.approved)
            if (comparison == 0) {
                a.user.id.compareTo(b.user.id)
            } else {
                comparison
            }
        }
    }
}