package com.suenara.gitlabstats.repository.project

import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.repository.LocalCacheSource

class ProjectRepository(
    private val localDataSource: LocalCacheSource<Project>,
    private val remoteDataSource: ExtendedDataSource<Project>,
){
    suspend fun getAll(): List<Project> {
        val projects = remoteDataSource.getAll()
        localDataSource.putAll(projects)
        return projects
    }

    suspend fun getById(id: Long): Project {
        val localProject = localDataSource.getById(id)
        return if (localProject == null) {
            val remoteProject = remoteDataSource.getById(id)
            if (remoteProject != null) {
                localDataSource.put(remoteProject)
            }
            requireNotNull(localDataSource.getById(id)) { "Project with id=$id is not found" }
        } else {
            localProject
        }
    }

    suspend fun find(name: String): List<Project> {
        val projects = remoteDataSource.find(name)
        localDataSource.putAll(projects)
        return projects.sortedByDescending { name == it.name }
    }
}