package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User

class UserRepository(
    private val localDataSource: UserDataSource,
    private val remoteDataSource: UserDataSource,
) {
    suspend fun getUser(id: Long): User {
        val localUser = localDataSource.getById(id)
        return if (localUser == null) {
            val remoteUser = remoteDataSource.getById(id)
            if (remoteUser != null) {
                localDataSource.put(remoteUser)
            }
            requireNotNull(localDataSource.getById(id)) { "User with id=$id is not found" }
        } else {
            localUser
        }
    }

    suspend fun getAll(): List<User> {
//        return localDataSource.getAll()
        return remoteDataSource.getAll().onEach { localDataSource.put(it) }
    }

    suspend fun find(query: String): List<User> {
        val localResult = localDataSource.find(query)
        return if (localResult.none { it.name.equals(query, true) || it.username.equals(query, true) }) {
            remoteDataSource.find(query).onEach { localDataSource.put(it) }
        } else {
            localResult
        }
    }

    suspend fun getProjectMembers(projectId: Long): List<User> {
        return remoteDataSource.getProjectMembers(projectId).onEach { localDataSource.put(it) }
    }

    suspend fun getGroupMembers(groupId: Long): List<User> {
        return remoteDataSource.getGroupMembers(groupId).onEach { localDataSource.put(it) }
    }
}