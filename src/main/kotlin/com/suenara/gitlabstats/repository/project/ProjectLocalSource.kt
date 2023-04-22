package com.suenara.gitlabstats.repository.project

import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.storage.ProjectData
import com.suenara.gitlabstats.storage.ProjectData_
import io.objectbox.Box
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder

class ProjectLocalSource(private val projectStorage: Box<ProjectData>, private val mapper: ProjectDataMapper) :
    ExtendedDataSource<Project> {
    override suspend fun getAll(): List<Project> {
        return projectStorage.all.map(mapper::projectFromData)
    }

    override suspend fun getById(id: Long): Project? {
        return projectStorage.get(id)?.let(mapper::projectFromData)
    }

    override suspend fun put(item: Project) {
        mapper.dataFromProject(item).let {
            projectStorage.put(it)
        }
    }

    override suspend fun find(query: String): List<Project> {
        return projectStorage.query {
            contains(ProjectData_.name, query, QueryBuilder.StringOrder.CASE_INSENSITIVE)
        }.find().map(mapper::projectFromData)
    }
}