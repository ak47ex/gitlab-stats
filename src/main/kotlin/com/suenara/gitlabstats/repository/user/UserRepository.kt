package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User

class UserRepository(
    private val localDataSource: UserCacheSource,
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
        val users = remoteDataSource.getAll()
        localDataSource.putAll(users)
        return users
    }

    suspend fun find(query: String): List<User> {
        val localResult = localDataSource.find(query)
        return if (localResult.none { it.name.equals(query, true) || it.username.equals(query, true) }) {
            val users = remoteDataSource.find(query)
            localDataSource.putAll(users)
            users
        } else {
            localResult
        }
    }

    suspend fun getProjectMembers(projectId: Long): List<User> {
        val users = remoteDataSource.getProjectMembers(projectId)
        localDataSource.putAll(users)
        return users
    }

    suspend fun getGroupMembers(groupId: Long): List<User> {
        val users = remoteDataSource.getGroupMembers(groupId)
        localDataSource.putAll(users)
        return users
    }
}