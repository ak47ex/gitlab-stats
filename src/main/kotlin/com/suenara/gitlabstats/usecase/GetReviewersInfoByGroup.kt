package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.group.GroupRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.concurrentMap
import com.suenara.gitlabstats.util.flatten
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.toSet
import java.util.*

class GetReviewersInfoByGroup(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val groupRepository: GroupRepository,
    private val getReviewersInfo: GetReviewersInfo,
) {

    suspend operator fun invoke(
        projectId: Long,
        vararg groupNames: String
    ): Collection<GetReviewersInfo.ReviewerInfo> {
        val groupIds: LongArray = groupNames.asFlow()
            .concurrentMap { groupName -> groupRepository.find(groupName).first().id }
            .toList()
            .toLongArray()
        return invoke(projectId, *groupIds)
    }


    suspend operator fun invoke(
        projectName: String,
        vararg groupNames: String
    ): Collection<GetReviewersInfo.ReviewerInfo> {
        val project = projectRepository.find(projectName).first()
        val groupIds: LongArray = groupNames.asFlow()
            .concurrentMap { groupName -> groupRepository.find(groupName).first().id }
            .toList()
            .toLongArray()
        return invoke(project.id, *groupIds)
    }

    suspend operator fun invoke(projectName: String, vararg groupIds: Long = LongArray(0)): Collection<GetReviewersInfo.ReviewerInfo> {
        val project = projectRepository.find(projectName).first()
        return invoke(project.id, *groupIds)
    }

    suspend operator fun invoke(projectId: Long, vararg groupIds: Long = LongArray(0)): Collection<GetReviewersInfo.ReviewerInfo> {
        val members = if (groupIds.isEmpty()) {
            userRepository.getProjectMembers(projectId)
        } else {
            groupIds.asFlow()
                .concurrentMap { gid -> userRepository.getGroupMembers(gid) }
                .flatten()
                .toSet(TreeSet(Comparator.comparingLong(User::id)))
        }
        return getReviewersInfo(projectId, *members.map { it.id }.toLongArray())
    }
}