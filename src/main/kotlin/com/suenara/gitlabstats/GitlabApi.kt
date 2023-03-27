package com.suenara.gitlabstats

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class GitlabApi(
    gitlabUrl: String,
    private val privateToken: String,
) {

    private val client by lazy {
        HttpClient.newHttpClient()
    }

    private val apiUrl = "https://$gitlabUrl/api/v4"

    fun getProjectMergeRequests(projectId: Int): String = "$apiUrl/projects/$projectId/merge_requests"

    fun getProjectMergeRequests(uri: String): Request {
        return HttpRequest.newBuilder(URI.create(uri))
            .GET()
            .header("Private-Token", privateToken)
            .build()
            .let { RequestImpl(it) }
    }

    fun getApprovesCount(projectId: Int, userId: Long): Request {
        return HttpRequest.newBuilder(URI.create("$apiUrl/projects/$projectId/merge_requests?approved_by_ids[]=$userId&state=merged&per_page=1"))
            .method("HEAD", HttpRequest.BodyPublishers.noBody())
            .header("Private-Token", privateToken)
            .build()
            .let { RequestImpl(it) }
    }

    fun getUser(userId: Long): Request {
        return HttpRequest.newBuilder(URI.create("$apiUrl/users/$userId"))
            .GET()
            .header("Private-Token", privateToken)
            .build()
            .let { RequestImpl(it) }
    }

    fun execute(request: Request): Response {
        request as RequestImpl
        val bodyHandler = if (request.httpRequest.method().equals("HEAD", true)) {
            HttpResponse.BodyHandlers.discarding()
        } else {
            HttpResponse.BodyHandlers.ofString()
        }
        return client.send(request.httpRequest, bodyHandler).let { ResponseImpl(it) }
    }

    inline fun <reified T> executeAs(request: Request): T {
        return execute(request).body().let {
            val json = Json {
                this.ignoreUnknownKeys = true
            }
            json.decodeFromJsonElement(serializer(T::class.java), it) as T
        }
    }

    interface Request {

    }

    private class RequestImpl(val httpRequest: HttpRequest) : Request

    interface Response {

        fun headers(): Map<String, List<String>>
        fun body(): JsonElement
    }

    private class ResponseImpl(val httpResponse: HttpResponse<out Any>) : Response {
        override fun headers(): Map<String, List<String>> {
            return httpResponse.headers().map()
        }

        override fun body(): JsonElement {
            return httpResponse.body().let { body ->
                val json = Json {
                    this.ignoreUnknownKeys = true
                }
                json.parseToJsonElement(body.toString())
            }
        }
    }
}