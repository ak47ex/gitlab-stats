package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.repository.LocalCacheSource

class GroupRepository(
    private val localDataSource: LocalCacheSource<Group>,
    private val remoteDataSource: ExtendedDataSource<Group>,
){
    suspend fun getAll(): List<Group> {
        return remoteDataSource.getAll().onEach { localDataSource.put(it) }
    }

    suspend fun getById(id: Long): Group {
        val localGroup = localDataSource.getById(id)
        return if (localGroup == null) {
            val remoteGroup = remoteDataSource.getById(id)
            if (remoteGroup != null) {
                localDataSource.put(remoteGroup)
            }
            requireNotNull(localDataSource.getById(id)) { "Group with id=$id is not found" }
        } else {
            localGroup
        }
    }

    suspend fun find(name: String): List<Group> {
        return remoteDataSource.find(name).onEach { localDataSource.put(it) }.sortedByDescending { name == it.name }
    }
}