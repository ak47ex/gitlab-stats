package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.executeFor
import com.suenara.gitlabstats.util.pagination

class UserRemoteSource(private val api: GitlabApi) : UserDataSource {
    override suspend fun getAll(): List<User> {
        return pagination { page, perPage -> api.getUsers(page, perPage) }
    }

    override suspend fun getById(id: Long): User? {
        return api.getUser(id).executeFor()
    }

    override suspend fun put(item: User) =
        throw UnsupportedOperationException("Creating user in remote source is not available")

    override suspend fun find(query: String): List<User> {
        return pagination { page, perPage -> api.findUsers(query, page, perPage) }
    }

    override suspend fun getProjectMembers(projectId: Long): List<User> {
        return pagination { page, perPage -> api.getProjectMembers(projectId, page, perPage) }
    }

    override suspend fun getGroupMembers(groupId: Long): List<User> {
        return pagination { page, perPage -> api.getGroupMembers(groupId, page, perPage) }
    }
}