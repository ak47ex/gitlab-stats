package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository

class GetProjectMembers(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
) {
    suspend operator fun invoke(projectName: String): List<User> {
        val project = projectRepository.findByName(projectName).first { it.name.equals(projectName, true) }
        return userRepository.getProjectMembers(project.id)
    }

    suspend operator fun invoke(projectId: Long): List<User> {
        val project = projectRepository.getById(projectId)
        return userRepository.getProjectMembers(project.id)
    }
}