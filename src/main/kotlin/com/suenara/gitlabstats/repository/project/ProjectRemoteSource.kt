package com.suenara.gitlabstats.repository.project;

import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.executeFor
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.util.pagination

class ProjectRemoteSource(private val api: GitlabApi) : ExtendedDataSource<Project> {
    override suspend fun getAll(): List<Project> = pagination<Project> { page, perPage ->
        api.getProjects(page, perPage)
    }

    override suspend fun getById(id: Long): Project? {
        return api.getProject(id).executeFor()
    }

    override suspend fun find(query: String): List<Project> = pagination<Project> { page, perPage ->
        api.findProjects(query, page, perPage)
    }

    override suspend fun put(item: Project) =
        throw UnsupportedOperationException("Creating project in remote source is not available")
}
