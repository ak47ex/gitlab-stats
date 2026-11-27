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
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.math.ceil
import kotlin.reflect.KClass

internal val json = JsonFactory()

internal suspend inline fun <reified T : Any> GitlabApi.Request.queryList(): List<T> {
    return execute()
        .wrapApiError { response ->
            mutableListOf<T>().also { response.readArrayTo(it) }
        }
}

internal suspend inline fun <reified T : Any> pagination(noinline query: suspend (page: Int, perPage: Int) -> GitlabApi.Request): List<T> =
    pagination(T::class, query)

internal suspend fun <T : Any> pagination(
    clazz: KClass<T>,
    query: suspend (page: Int, perPage: Int) -> GitlabApi.Request
): List<T> {
    val perPage = 50
    return query(1, perPage)
        .execute()
        .wrapApiError { response ->
            val items = mutableListOf<T>()
            response.readArrayTo(items, clazz)

            // Try x-total header first (faster, parallel loading)
            val total = response.paginationTotalOrNull
            if (total != null) {
                val pagesLeft = ceil(total / perPage.toDouble()).toInt()
                (2..pagesLeft).asFlow().concurrentMap { page ->
                    query(page, perPage).execute()
                }.collect { resp ->
                    resp.readArrayTo(items, clazz)
                }
            } else {
                // Fallback: use x-next-page header (sequential loading)
                var nextPage = response.nextPage
                while (nextPage != null) {
                    val resp = query(nextPage, perPage).execute()
                    resp.wrapApiError { r ->
                        r.readArrayTo(items, clazz)
                        nextPage = r.nextPage
                    }
                }
            }
            items
        }
}

@OptIn(ExperimentalContracts::class)
inline fun <reified T> GitlabApi.Response.wrapApiError(block: (GitlabApi.Response) -> T): T {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }
    return try {
        block(this)
    } catch (t: Throwable) {
        runCatching {
            JsonFactory().decodeFromJsonElement(Error.serializer(), body())
        }.onSuccess { error ->
            L.error("Failed with error in response: ${error}")
            throw ApiException(error, t)
        }.onFailure {
            // Never log the body: API responses carry names, emails, note text and commit
            // messages, and this log outlives the token in CI artifacts. Code, content type
            // and body size are enough to tell a schema mismatch from a transport problem.
            val contentType = headers().entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()
            val bodyLength = runCatching { body().toString().length }.getOrNull()
            L.error("Failed with response: code=$code, content-type=$contentType, body-length=$bodyLength", t)
        }
        throw t
    }
}

@OptIn(InternalSerializationApi::class)
internal fun <T : Any> GitlabApi.Response.readArrayTo(destination: MutableList<T>, clazz: KClass<T>) {
    body().jsonArray.mapTo(destination) {
        json.decodeFromJsonElement(clazz.serializer(), it.jsonObject)
    }
}

internal inline fun <reified T : Any> GitlabApi.Response.readArrayTo(destination: MutableList<T>) =
    readArrayTo(destination, T::class)

internal val GitlabApi.Response.paginationTotalOrNull: Long?
    get() = headers()[PaginationHeader.TOTAL]?.firstOrNull()?.toLongOrNull()

internal val GitlabApi.Response.nextPage: Int?
    get() = headers()[PaginationHeader.NEXT_PAGE]?.firstOrNull()?.toIntOrNull()