package com.suenara.gitlabstats.util

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.Error
import com.suenara.gitlabstats.network.ApiException
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.PaginationHeader
import kotlinx.coroutines.flow.asFlow
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.serializer
import kotlin.math.ceil
import kotlin.reflect.KClass

internal suspend inline fun <reified T : Any> pagination(noinline query: suspend (page: Int, perPage: Int) -> GitlabApi.Request): List<T> =
    pagination(T::class, query)

@OptIn(InternalSerializationApi::class)
internal suspend fun <T : Any> pagination(
    clazz: KClass<T>,
    query: suspend (page: Int, perPage: Int) -> GitlabApi.Request
): List<T> {
    val perPage = 50
    val response = query(1, perPage).execute()
    try {
        val total = response.paginationTotal

        val json = JsonFactory()

        fun readTo(destination: MutableList<T>, response: GitlabApi.Response) {
            response.body().jsonArray.mapTo(destination) {
                json.decodeFromJsonElement(clazz.serializer(), it.jsonObject)
            }
        }

        val items = mutableListOf<T>()
        readTo(items, response)
        val pagesLeft = ceil(total / perPage.toDouble()).toInt()
        (2..pagesLeft).asFlow().concurrentMap { page ->
            query(page, perPage).execute()
        }.collect { response ->
            readTo(items, response)
        }
        return items
    } catch (t: Throwable) {
        runCatching {
            JsonFactory().decodeFromJsonElement(Error.serializer(), response.body())
        }.onSuccess { error ->
            L.error("Failed with error in response: ${error}")
            throw ApiException(error, t)
        }.onFailure {
            L.error("Failed with response: ${response.body()}", t)
        }
        throw t
    }
}

internal val GitlabApi.Response.paginationTotal: Long
    get() = headers()[PaginationHeader.TOTAL]!!.first().toLong()