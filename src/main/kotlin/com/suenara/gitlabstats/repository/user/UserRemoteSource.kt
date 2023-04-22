package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.GitlabApi
import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.PaginationHeader
import com.suenara.gitlabstats.executeFor
import com.suenara.gitlabstats.model.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil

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

    private suspend fun pagination(query: suspend (page: Int, perPage: Int) -> GitlabApi.Request): List<User> {
        val perPage = 100
        val response = query(1, perPage).execute()
        val total = response.paginationTotal

        val json = JsonFactory()

        fun readTo(destination: MutableList<User>, response: GitlabApi.Response) {
            response.body().jsonArray.mapTo(destination) {
                json.decodeFromJsonElement(User.serializer(), it.jsonObject)
            }
        }

        val users = mutableListOf<User>()
        readTo(users, response)
        val pagesLeft = ceil(total / perPage.toDouble()).toInt()
        val scope = CoroutineScope(coroutineContext)
        (2..pagesLeft).map { page ->
            scope.async { query(page, perPage).execute() }
        }.forEach { response ->
            readTo(users, response.await())
        }
        return users
    }

    private val GitlabApi.Response.paginationTotal: Long
        get() = headers()[PaginationHeader.TOTAL]!!.first().toLong()
}