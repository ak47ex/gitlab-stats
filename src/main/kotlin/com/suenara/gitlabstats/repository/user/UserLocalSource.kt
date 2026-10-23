package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.storage.UserData
import com.suenara.gitlabstats.storage.UserData_
import io.objectbox.Box

class UserLocalSource(private val userStorage: Box<UserData>, private val mapper: UserDataMapper) :
    UserDataSource {
    override suspend fun getAll(): List<User> {
        return userStorage.all.map(mapper::userFromData)
    }

    override suspend fun getById(id: Long): User? {
        return userStorage.get(id)?.let(mapper::userFromData)
    }

    override suspend fun put(item: User) {
        mapper.dataFromUser(item).let {
            userStorage.put(it)
        }
    }

    override suspend fun find(query: String): List<User> {
        return userStorage.query(UserData_.username.contains(query).or(UserData_.name.contains(query)))
            .build()
            .use { it.find() }
            .map(mapper::userFromData)
    }

    override suspend fun getProjectMembers(projectId: Long): List<User> = emptyList()

    override suspend fun getGroupMembers(groupId: Long): List<User> = emptyList()
}