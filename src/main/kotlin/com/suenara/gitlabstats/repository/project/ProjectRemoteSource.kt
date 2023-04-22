package com.suenara.gitlabstats.repository.project;

import com.suenara.gitlabstats.GitlabApi
import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.PaginationHeader
import com.suenara.gitlabstats.asyncMap
import com.suenara.gitlabstats.executeFor
import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.repository.ExtendedDataSource
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.math.ceil

public class ProjectRemoteSource(private val api: GitlabApi) : ExtendedDataSource<Project> {
    override suspend fun getAll(): List<Project> {
        val perPage = 50
        val response = api.getProjects(1, perPage).execute()
        val total = response.paginationTotal

        val json = JsonFactory()

        fun readTo(destination: MutableList<Project>, response: GitlabApi.Response) {
            response.body().jsonArray.mapTo(destination) {
                json.decodeFromJsonElement(Project.serializer(), it.jsonObject)
            }
        }

        val projects = mutableListOf<Project>()
        readTo(projects, response)
        val pagesLeft = ceil(total / perPage.toDouble()).toInt()
        (2..pagesLeft).asyncMap { page ->
            api.getProjects(page, perPage).execute().let { response ->
                readTo(projects, response)
            }
        }
        return projects
    }

    override suspend fun getById(id: Long): Project? {
        return api.getProject(id).executeFor()
    }

    override suspend fun find(query: String): List<Project> {
        val perPage = 50
        val response = api.findProjects(query, 1, perPage).execute()
        val total = response.paginationTotal

        val json = JsonFactory()

        fun readTo(destination: MutableList<Project>, response: GitlabApi.Response) {
            response.body().jsonArray.mapTo(destination) {
                json.decodeFromJsonElement(Project.serializer(), it.jsonObject)
            }
        }

        val projects = mutableListOf<Project>()
        readTo(projects, response)
        val pagesLeft = ceil(total / perPage.toDouble()).toInt()
        (2..pagesLeft).asyncMap { page ->
            api.findProjects(query, page, perPage).execute().let { response ->
                readTo(projects, response)
            }
        }
        return projects
    }

    override suspend fun put(item: Project) =
        throw UnsupportedOperationException("Creating project in remote source is not available")

    private val GitlabApi.Response.paginationTotal: Long
        get() = headers()[PaginationHeader.TOTAL]!!.first().toLong()
}
