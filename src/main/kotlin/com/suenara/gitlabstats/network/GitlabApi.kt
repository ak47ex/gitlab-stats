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
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

class GitlabApi(
    gitlabUrl: String,
    private val privateToken: String
) {

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .version(HttpClient.Version.HTTP_2)
        .build()

    private val rateLimiter = RateLimiter()

    // Счётчик физических HTTP-попыток: ретраи считаются отдельно, потому что нагрузку
    // на сервер создаёт каждая попытка, а не каждый логический запрос.
    private val requestsMade = AtomicLong()

    // Диагностика молчаливых зависаний в CI (td-066): сколько обменов сейчас в полёте
    // и когда начался или завершился последний. Watchdog в Main решает о дампе стеков
    // по максимуму из времени с последнего завершённого действия
    // (ActionController.sinceLastCompletionMillis()) и простоя HTTP, причём
    // простой HTTP учитывается только пока есть обмены в полёте: без этого «запросов
    // нет вообще» выглядело бы зависанием. Слой, в котором залипло, значения не имеет.
    private val inFlight = java.util.concurrent.atomic.AtomicInteger()
    private val lastActivityAt = AtomicLong(System.currentTimeMillis())

    fun inFlightCount(): Int = inFlight.get()

    /**
     * Время с последнего старта или завершения физического обмена с GitLab. До первого
     * обмена отсчёт идёт от конструирования объекта. Учитываются только обмены этого
     * клиента: запросы LLM (свой HttpClient) и локальные фазы (ObjectBox, генерация
     * отчётов) метку не сдвигают.
     */
    fun sinceLastActivityMillis(): Long = System.currentTimeMillis() - lastActivityAt.get()

    private val apiUrl = "https://${bareHost(gitlabUrl)}/api/v4"

    // Бюджет одного обмена запрос-ответ. connectTimeout клиента покрывает только
    // установку соединения: без ограничения обмена запрос, зависший на оборванном
    // HTTP/2-соединении (сервер закрыл простаивающий стрим), не завершится сам.
    // Причина наблюдённых молчаливых зависаний CI не установлена (td-066).
    private val requestTimeout = Duration.ofSeconds(120)

    private fun request(url: String): HttpRequest = try {
        HttpRequest.newBuilder(URI.create(url))
            .timeout(requestTimeout)
            .GET()
            .header("Private-Token", privateToken)
            .build()
    } catch (e: IllegalArgumentException) {
        // URI.create and header() quote the offending value in the message, and ActionController
        // logs exception messages together with the stack trace. Rethrow without the URL, the
        // token or the original as cause: any of them would leak a PAT or query data into the log.
        throw IllegalArgumentException("Could not build GitLab API request: invalid URL, token or request parameters")
    }

    fun get(query: String): Request {
        return request("${apiUrl}/$query").let { RequestImpl(this, it) }
    }

    fun post(query: String, args: Map<String, Any?>): Request {
        TODO("Custom post query is not supported yet!")
    }

    /**
     * Число физических HTTP-попыток, сделанных клиентом, включая повторы после ошибок.
     */
    fun requestCount(): Long = requestsMade.get()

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

    // Delegates to the request's own execute() so this entry point shares the retry loop,
    // the rate limiter and the physical-attempt counter with every other caller.
    suspend fun execute(request: Request): Response = request.execute()

    private fun execute(request: HttpRequest): Response {
        val bodyHandler = if (request.method().equals("HEAD", true)) {
            HttpResponse.BodyHandlers.discarding()
        } else {
            HttpResponse.BodyHandlers.ofString()
        }
        // Метка выставляется до инкремента, чтобы watchdog не увидел inFlight > 0
        // со старым штампом и не принял только что начатый обмен за зависание.
        lastActivityAt.set(System.currentTimeMillis())
        inFlight.incrementAndGet()
        return try {
            client.send(request, bodyHandler).let { ResponseImpl(it) }
        } finally {
            inFlight.decrementAndGet()
            lastActivityAt.set(System.currentTimeMillis())
        }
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
                L.warn("$message (${MAX_RETRIES - remainingRetries}/$MAX_RETRIES): ${safeUri()}")
                delay(backoffMillis ?: Random.nextLong(100, 1000))
                return true
            }

            while (true) {
                try {
                    // Один пермит рейт-лимита на каждую физическую попытку: цепочка
                    // ретраев до MAX_RETRIES + 1 запросов не должна умножать нагрузку
                    // на сервер под одним пермитом.
                    val result = api.rateLimiter.withLimit {
                        // withTimeout покрывает весь обмен, включая чтение тела ответа:
                        // HttpRequest.timeout() ограничивает только фазу заголовков, а
                        // зависшее тело ответа им не ловится. runInterruptible обязателен -
                        // прерывание потока единственный способ прервать client.send().
                        withTimeout(api.requestTimeout.toMillis()) {
                            runInterruptible(Dispatchers.IO) {
                                api.requestsMade.incrementAndGet()
                                api.execute(httpRequest)
                            }
                        }
                    }
                    when {
                        result.code == 200 -> return result
                        // Временные сбои: тот же запрос может позднее пройти.
                        // 429 приходит с серверной задержкой (Retry-After).
                        result.code == 429 -> {
                            val backoff = retryAfterMillis(result)
                            if (!scheduleRetry("Rate limited with HTTP 429", backoff)) {
                                L.error("Giving up after $MAX_RETRIES retries on HTTP 429: ${safeUri()}")
                                // Ретраи 429 исчерпаны: не отдаём не-200 вызывающему -
                                // он принял бы тело ошибки за данные и отчёт молча вышел бы
                                // неполным. Отказ остаётся в логе выше; исключение прерывает
                                // лишь тех вызывающих, кто его не глотает (per-MR потребители
                                // пока оборачивают запрос в runCatching).
                                throw RetryExhaustedException("Rate limited with HTTP 429 after $MAX_RETRIES retries: ${safeUri()}")
                            }
                        }
                        result.code >= 500 -> {
                            if (!scheduleRetry("Request failed with HTTP ${result.code}")) {
                                L.error("Giving up after $MAX_RETRIES retries on HTTP ${result.code}: ${safeUri()}")
                                throw RetryExhaustedException("Request failed with HTTP ${result.code} after $MAX_RETRIES retries: ${safeUri()}")
                            }
                        }
                        // Постоянные сбои (4xx кроме 429, неожиданные 3xx): повтор
                        // идентичного запроса никогда не превратит их в успех,
                        // поэтому ответ сразу уходит вызывающему.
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
                        L.error("Giving up after $MAX_RETRIES retries on request timeout: ${safeUri()}")
                        throw IOException("Request timed out after $MAX_RETRIES retries: ${safeUri()}", e)
                    }
                } catch (e: RetryExhaustedException) {
                    // Ветки 429/5xx уже написали L.error в ветке-источнике; здесь
                    // только проброс, чтобы не удвоить запись при повторном перехвате.
                    throw e
                } catch (e: IOException) {
                    // Покрывает и HttpTimeoutException (timeout фазы заголовков), и
                    // обрывы соединения (connection reset / GOAWAY на мёртвом
                    // HTTP/2-соединении). Все запросы GET - идемпотентны, ретрай
                    // безопасен.
                    if (!scheduleRetry("Request failed with ${e.javaClass.simpleName}")) {
                        L.error("Giving up after $MAX_RETRIES retries on transport error (${e.javaClass.simpleName}): ${safeUri()}")
                        throw e
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("Should not reach here")
        }

        // Retry-After - это либо delay-seconds, либо HTTP-date (RFC 7231, 7.1.3).
        // Возвращает null при отсутствии или неразбираемом заголовке - вызывающий
        // откатывается на случайный backoff. Значение клампится: дата в прошлом
        // означает "retry now", а абсурдно большое значение не должно подвешивать
        // джобу на часы.
        private fun retryAfterMillis(response: Response): Long? {
            val header = response.headers()["Retry-After"]?.firstOrNull()?.trim() ?: return null
            // Секунды клампим до умножения: при большом значении seconds * 1000
            // переполняет Long, даёт отрицательное число, и итоговый кламп зажал бы
            // его в 0 (мгновенный ретрай) вместо верхней границы.
            val millis = header.toLongOrNull()?.let { seconds -> seconds.coerceIn(0L, MAX_RETRY_AFTER_MILLIS / 1000) * 1000 }
                ?: runCatching {
                    Duration.between(Instant.now(), ZonedDateTime.parse(header, RFC_1123_DATE_TIME).toInstant()).toMillis()
                }.getOrNull()
                ?: return null
            return millis.coerceIn(0L, MAX_RETRY_AFTER_MILLIS)
        }

        // Log-safe form of the request URI. userinfo is still dropped as defense-in-depth, but
        // --url is normalized by bareHost, so credentials no longer reach the URI along today's
        // paths. The query string is dropped because it can carry user names (search, author
        // filters). Only scheme, host, port and path are shown in logs and exception text.
        private fun safeUri(): String {
            val uri = httpRequest.uri()
            val host = uri.host ?: return "<redacted>"
            val port = if (uri.port != -1) ":${uri.port}" else ""
            return "${uri.scheme}://$host$port${uri.path ?: ""}"
        }

        companion object {
            private const val MAX_RETRIES = 3

            // Верхняя граница ожидания из серверного Retry-After.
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

    private companion object {
        // The URL is combined with an https:// scheme in apiUrl above, so a bare host[:port]
        // is the expected form, but the README passes a scheme ("https://gitlab.company.com")
        // and git-clone-style credentials ("oauth2:<PAT>@host") reach here as well. Strip the
        // scheme, trailing slashes and any userinfo, otherwise a PAT inside the URI would reach
        // logs and exception text via safeUri(). A remainder with a path, query, fragment or
        // whitespace is rejected outright: it would either break URI parsing or smuggle extra
        // data into those same strings. The check runs before userinfo is stripped, otherwise
        // "<host>/path@other" or "<host>?q=a@other" would cut the forbidden character together
        // with the credentials and let the request reach an attacker-controlled host. The
        // rejection message never echoes the value - it may carry a PAT.
        private fun bareHost(raw: String): String {
            val withoutScheme = raw.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").trimEnd('/')
            require(withoutScheme.isNotEmpty()) { "--url must not be empty: expected host[:port]" }
            require(withoutScheme.none { it == '/' || it == '?' || it == '#' || it.isWhitespace() }) {
                "--url must be a bare host[:port]: scheme and credentials are stripped, but a path, query, fragment or whitespace is not allowed"
            }
            // Everything up to the last '@' is userinfo (credentials), never part of the host.
            val host = withoutScheme.substringAfterLast('@')
            require(host.isNotEmpty()) { "--url must be a bare host[:port]" }
            return host
        }
    }
}

// Исчерпание ретраев в ветках 429/5xx. Ветка-источник пишет L.error перед броском,
// поэтому отдельный catch того же try перехватывает его и пробрасывает без повторного
// лога - так каждое исчерпание оставляет в логе ровно одну error-строку. Наследник
// IOException, поэтому потребители, ловящие IOException, его не различают.
private class RetryExhaustedException(message: String) : IOException(message)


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