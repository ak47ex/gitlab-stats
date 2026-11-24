package com.suenara.gitlabstats.network

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.L
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
import kotlin.coroutines.coroutineContext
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
        override suspend fun execute(): Response {
            var remainingRetries = MAX_RETRIES

            // Единый путь ретрая: декремент + лог + backoff. false - попытки исчерпаны.
            suspend fun scheduleRetry(message: String, backoffMillis: Long? = null): Boolean {
                if (remainingRetries <= 0) return false
                remainingRetries--
                L.warn("$message (${MAX_RETRIES - remainingRetries}/$MAX_RETRIES): ${httpRequest.uri()}")
                delay(backoffMillis ?: Random.nextLong(100, 1000))
                return true
            }

            while (true) {
                try {
                    // One rate-limit permit per physical attempt: a retry chain of up to
                    // MAX_RETRIES + 1 requests must not multiply the load on the server
                    // under a single permit.
                    val result = api.rateLimiter.withLimit {
                        // withTimeout покрывает весь обмен, включая чтение тела ответа:
                        // HttpRequest.timeout() ограничивает только фазу заголовков, а
                        // зависшее тело ответа им не ловится. runInterruptible обязателен -
                        // прерывание потока единственный способ прервать client.send().
                        withTimeout(api.requestTimeout.toMillis()) {
                            runInterruptible(Dispatchers.IO) { api.execute(httpRequest) }
                        }
                    }
                    when {
                        result.code == 200 -> return result
                        // Transient failures: the same request may still succeed later.
                        // 429 comes with a server-provided delay (Retry-After).
                        result.code == 429 -> {
                            val backoff = retryAfterMillis(result)
                            if (!scheduleRetry("Rate limited with HTTP 429", backoff)) {
                                return result
                            }
                        }
                        result.code >= 500 -> {
                            if (!scheduleRetry("Request failed with HTTP ${result.code}")) {
                                return result
                            }
                        }
                        // Permanent failures (4xx other than 429, unexpected 3xx):
                        // repeating the identical request can never turn them into a
                        // success, so they go straight back to the caller.
                        else -> return result
                    }
                } catch (e: TimeoutCancellationException) {
                    // Дедлайн withTimeout. Сначала отсекаем внешнюю отмену корутины -
                    // её глотать нельзя (structured concurrency).
                    coroutineContext.ensureActive()
                    // TimeoutCancellationException - наследник CancellationException:
                    // наружу из suspend-функции его выпускать нельзя, upstream трактует
                    // его как отмену корутины и роняет весь батч. Маппим в IOException.
                    if (!scheduleRetry("Request timed out")) {
                        throw IOException("Request timed out after $MAX_RETRIES retries: ${httpRequest.uri()}", e)
                    }
                } catch (e: IOException) {
                    // Покрывает и HttpTimeoutException (timeout фазы заголовков), и
                    // обрывы соединения (connection reset / GOAWAY на мёртвом
                    // HTTP/2-соединении). Все запросы GET - идемпотентны, ретрай
                    // безопасен.
                    if (!scheduleRetry("Request failed with ${e.javaClass.simpleName}: ${e.message}")) throw e
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("Should not reach here")
        }

        // Retry-After is either delay-seconds or an HTTP-date (RFC 7231, section 7.1.3).
        // Returns null when the header is missing or unparsable, so the caller falls
        // back to random backoff. The value is clamped: a date already in the past
        // means "retry now", and an absurdly large value must not park the job for hours.
        private fun retryAfterMillis(response: Response): Long? {
            val header = response.headers()["Retry-After"]?.firstOrNull()?.trim() ?: return null
            val millis = header.toLongOrNull()?.let { seconds -> seconds * 1000 }
                ?: runCatching {
                    Duration.between(Instant.now(), ZonedDateTime.parse(header, RFC_1123_DATE_TIME).toInstant()).toMillis()
                }.getOrNull()
                ?: return null
            return millis.coerceIn(0L, MAX_RETRY_AFTER_MILLIS)
        }

        companion object {
            private const val MAX_RETRIES = 3

            // Upper bound for a server-provided Retry-After wait.
            private const val MAX_RETRY_AFTER_MILLIS = 300_000L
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