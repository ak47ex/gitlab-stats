package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.util.asyncMap

class GetOpenMergeRequests(
    private val userRepo: UserRepository,
    private val projectRepo: ProjectRepository,
    private val mergeRequestsRepo: MergeRequestRepository,
) {

    suspend operator fun invoke(projectId: Long, users: Iterable<String>): Map<User, List<MergeRequest>> {
        return load(projectId, loadUsers(users))
    }
    suspend operator fun invoke(project: String, users: Iterable<String>): Map<User, List<MergeRequest>> {
        val project = projectRepo.find(project).first()
        return load(project.id, loadUsers(users))
    }
    suspend operator fun invoke(projectId: Long, user: String): Map<User, List<MergeRequest>> {
        return load(projectId, loadUsers(listOf(user)))
    }
    suspend operator fun invoke(project: String, user: String): Map<User, List<MergeRequest>> {
        val project = projectRepo.find(project).first()
        return load(project.id, loadUsers(listOf(user)))
    }

    private suspend fun load(projectId: Long, users: Iterable<User>): Map<User, List<MergeRequest>> {
        return users.associateWith { user ->
            mergeRequestsRepo.getAllOpenedFromAuthor(projectId, user.id)
        }
    }

    private suspend fun loadUsers(users: Iterable<String>): Collection<User> = users.asyncMap { name ->
        userRepo
            .find(name)
            .find { user -> user.username.equals(name, true) }
            .let {
                requireNotNull(it) { "User \"$name\" is not found!" }
            }
    }
}