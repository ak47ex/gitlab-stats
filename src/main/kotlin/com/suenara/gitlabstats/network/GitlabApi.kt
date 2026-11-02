package com.suenara.gitlabstats.network

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import kotlin.random.Random

class GitlabApi(
    gitlabUrl: String,
    private val privateToken: String,
    requestsPerSecond: Int = 10
) {

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .version(HttpClient.Version.HTTP_2)
        .build()

    private val rateLimiter = RateLimiter(requestsPerSecond)

    private val apiUrl = "https://$gitlabUrl/api/v4"

    // Таймаут на весь обмен запрос-ответ. connectTimeout клиента покрывает только
    // установку соединения: без этого таймаута запрос, зависший на оборванном
    // HTTP/2-соединении (сервер закрыл простаивающий стрим), ждёт вечно -
    // CI-джоба молча умирает по stuck_or_timeout (см. лог job 397936273).
    private val requestTimeout = Duration.ofSeconds(120)

    private fun request(url: String): HttpRequest = HttpRequest.newBuilder(URI.create(url))
        .timeout(requestTimeout)
        .GET()
        .header("Private-Token", privateToken)
        .build()

    fun get(query: String): Request {
        return request("${apiUrl}/$query").let { RequestImpl(this, it) }
    }

    fun post(query: String, args: Map<String, Any?>): Request {
        TODO("Custom post query is not supported yet!")
    }

    fun getGroups(page: Int, perPage: Int): Request {
        return request("$apiUrl/groups?all_available=true&top_level_only=false&owned=false&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun findGroups(query: String, page: Int, perPage: Int): Request {
        return request("$apiUrl/groups?all_available=true&top_level_only=false&owned=false&search=$query&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getGroup(groupId: Long): Request {
        return request("$apiUrl/groups/$groupId").let { RequestImpl(this, it) }
    }

    fun getGroupMembers(groupId: Long, page: Int, perPage: Int): Request {
        return request("$apiUrl/groups/$groupId/members/all?&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getUsers(page: Int, perPage: Int): Request {
        return request("$apiUrl/users?&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getUser(userId: Long): Request {
        return request("$apiUrl/users/$userId").let { RequestImpl(this, it) }
    }

    fun findUsers(query: String, page: Int, perPage: Int): Request {
        return request("$apiUrl/users?search=$query&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getProjectMembers(projectId: Long, page: Int, perPage: Int): Request {
        return request("$apiUrl/projects/$projectId/members/all?&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getProject(projectId: Long): Request {
        return request("$apiUrl/projects/$projectId").let { RequestImpl(this, it) }
    }

    fun getProjects(page: Int, perPage: Int): Request {
        return request("$apiUrl/projects?&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun findProjects(query: String, page: Int, perPage: Int): Request {
        return request("$apiUrl/projects?search=$query&page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getMrNotes(projectId: Long, mergeRequestIid: Long, page: Int, perPage: Int): Request {
        return request("$apiUrl/projects/$projectId/merge_requests/$mergeRequestIid/notes?page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getMrChanges(projectId: Long, mergeRequestIid: Long): Request {
        return request("$apiUrl/projects/$projectId/merge_requests/$mergeRequestIid/changes").let { RequestImpl(this, it) }
    }

    fun getMrDiscussions(projectId: Long, mergeRequestIid: Long, page: Int, perPage: Int): Request {
        return request("$apiUrl/projects/$projectId/merge_requests/$mergeRequestIid/discussions?page=$page&per_page=$perPage").let { RequestImpl(this, it) }
    }

    fun getUserEvents(userId: Long, page: Int, perPage: Int, action: String? = null, targetType: String? = null, before: String? = null, after: String? = null): Request {
        val queryParams = buildString {
            append("page=$page&per_page=$perPage")
            action?.let { append("&action=$it") }
            targetType?.let { append("&target_type=$it") }
            before?.let { append("&before=$it") }
            after?.let { append("&after=$it") }
        }
        return request("$apiUrl/users/$userId/events?$queryParams").let { RequestImpl(this, it) }
    }

    fun getProjectCommits(projectId: Long, page: Int, perPage: Int, refName: String? = null, since: String? = null, until: String? = null, withStats: Boolean = true): Request {
        val queryParams = buildString {
            append("page=$page&per_page=$perPage")
            append("&with_stats=$withStats")
            refName?.let { append("&ref_name=$it") }
            since?.let { append("&since=$it") }
            until?.let { append("&until=$it") }
        }
        return request("$apiUrl/projects/$projectId/repository/commits?$queryParams").let { RequestImpl(this, it) }
    }

    suspend fun execute(request: Request): Response {
        return execute((request as RequestImpl).httpRequest)
    }

    private fun execute(request: HttpRequest): Response {
        val bodyHandler = if (request.method().equals("HEAD", true)) {
            HttpResponse.BodyHandlers.discarding()
        } else {
            HttpResponse.BodyHandlers.ofString()
        }
        return client.send(request, bodyHandler).let { ResponseImpl(it) }
    }

    interface Request {
        suspend fun execute(): Response
    }

    private class RequestImpl(val api: GitlabApi, val httpRequest: HttpRequest) : Request {
        override suspend fun execute(): Response = api.rateLimiter.withLimit {
            var retryCount = 3
            while (true) {
                try {
                    val result = withContext(Dispatchers.IO) { api.execute(httpRequest) }
                    if (result.code == 200 || retryCount <= 0) {
                        return@withLimit result
                    } else {
                        retryCount--
                        delay(Random.nextLong(100, 1000))
                    }
                } catch (e: HttpTimeoutException) {
                    // Таймаут ретраим как временный сбой: оборванное HTTP/2-соединение
                    // лечится повтором на свежем соединении
                    if (retryCount <= 0) {
                        throw e
                    }
                    retryCount--
                    L.warn("Request timed out, retrying (${3 - retryCount}/3): ${httpRequest.uri()}")
                    delay(Random.nextLong(100, 1000))
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("Should not reach here")
        }
    }

    interface Response {
        val code: Int
        fun headers(): Map<String, List<String>>
        fun body(): JsonElement
    }

    private class ResponseImpl(val httpResponse: HttpResponse<out Any>) : Response {

        override val code: Int
            get() = httpResponse.statusCode()

        override fun headers(): Map<String, List<String>> {
            return httpResponse.headers().map()
        }

        override fun body(): JsonElement {
            return httpResponse.body().let { body ->
                val json = JsonFactory()
                json.parseToJsonElement(body.toString())
            }
        }
    }
}


suspend inline fun <reified T> GitlabApi.executeFor(request: GitlabApi.Request): T {
    return execute(request).body().let {
        val json = JsonFactory()
        json.decodeFromJsonElement(serializer(T::class.java), it) as T
    }
}


suspend inline fun <reified T> GitlabApi.Request.executeFor(): T {
    return execute().body().let {
        val json = JsonFactory()
        try {
            json.decodeFromJsonElement(serializer(T::class.java), it) as T
        } catch (t: Throwable) {
            L.warn(t)
            throw t
        }
    }
}