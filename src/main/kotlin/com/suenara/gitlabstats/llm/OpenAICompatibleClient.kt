package com.suenara.gitlabstats.llm

import com.suenara.gitlabstats.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * OpenAI-compatible API client.
 * Works with OpenAI, DeepSeek, Together, Groq, and any OpenAI-compatible endpoint.
 */
class OpenAICompatibleClient(
    private val config: LLMConfig
) : LLMClient {

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMinutes(5))
        .build()

    override val providerName: String = config.provider

    // Normalize base URL - ensure it ends with /v1 for OpenAI-compatible APIs
    private val apiBaseUrl: String = normalizeBaseUrl(config.baseUrl)

    private fun normalizeBaseUrl(url: String): String {
        val trimmed = url.trimEnd('/')
        return if (trimmed.endsWith("/v1")) {
            trimmed
        } else {
            "$trimmed/v1"
        }
    }

    override suspend fun complete(prompt: String, systemPrompt: String): String {
        val requestBody = buildRequestBody(prompt, systemPrompt)
        val request = buildRequest(requestBody)

        return withContext(Dispatchers.IO) {
            try {
                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())

                if (response.statusCode() != 200) {
                    L.error("LLM API error: ${response.statusCode()} - ${response.body()}")
                    throw LLMException("API request failed with status ${response.statusCode()}: ${response.body()}")
                }

                parseResponse(response.body())
            } catch (e: LLMException) {
                throw e
            } catch (e: Exception) {
                L.error("LLM request failed", e)
                throw LLMException("LLM request failed: ${e.message}", e)
            }
        }
    }

    /**
     * Test API connectivity with a minimal request.
     * Returns true if API is accessible and credentials are valid.
     */
    suspend fun testConnection(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                // Send a minimal test request
                val testRequestBody = buildJsonObject {
                    put("model", config.model)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", "test")
                        })
                    })
                    put("max_tokens", 1)
                }

                val request = HttpRequest.newBuilder()
                    .uri(URI.create("$apiBaseUrl/chat/completions"))
                    .header("Content-Type", "application/json")
                    .apply {
                        if (!config.apiKey.isNullOrBlank()) {
                            header("Authorization", "Bearer ${config.apiKey}")
                        }
                    }
                    .timeout(Duration.ofMinutes(5))
                    .POST(HttpRequest.BodyPublishers.ofString(Json.encodeToString(testRequestBody)))
                    .build()

                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                response.statusCode() == 200
            } catch (e: Exception) {
                L.error("LLM connection test failed", e)
                false
            }
        }
    }

    /**
     * Get detailed connection test result with error message.
     */
    suspend fun testConnectionWithDetails(): ConnectionTestResult {
        return withContext(Dispatchers.IO) {
            try {
                // First, try the /models endpoint (cheaper, no token consumption)
                val modelsRequest = HttpRequest.newBuilder()
                    .uri(URI.create("$apiBaseUrl/models"))
                    .header("Content-Type", "application/json")
                    .apply {
                        if (!config.apiKey.isNullOrBlank()) {
                            header("Authorization", "Bearer ${config.apiKey}")
                        }
                    }
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build()

                val modelsResponse = httpClient.send(modelsRequest, HttpResponse.BodyHandlers.ofString())

                when (modelsResponse.statusCode()) {
                    200 -> ConnectionTestResult(success = true, errorMessage = null)
                    401 -> {
                        val errorBody = parseErrorDetail(modelsResponse.body())
                        ConnectionTestResult(success = false, errorMessage = "Authentication failed: $errorBody")
                    }
                    403 -> {
                        val errorBody = parseErrorDetail(modelsResponse.body())
                        ConnectionTestResult(success = false, errorMessage = "Access forbidden: $errorBody")
                    }
                    else -> {
                        // If /models not available, try a minimal chat completion
                        testChatCompletion()
                    }
                }
            } catch (e: Exception) {
                L.error("LLM connection test failed", e)
                ConnectionTestResult(success = false, errorMessage = e.message ?: "Unknown error")
            }
        }
    }

    private fun testChatCompletion(): ConnectionTestResult {
        try {
            val testRequestBody = buildJsonObject {
                put("model", config.model)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", "Say 'ok'")
                    })
                })
                put("max_tokens", 5)
            }

            val request = HttpRequest.newBuilder()
                .uri(URI.create("$apiBaseUrl/chat/completions"))
                .header("Content-Type", "application/json")
                .apply {
                    if (!config.apiKey.isNullOrBlank()) {
                        header("Authorization", "Bearer ${config.apiKey}")
                    }
                }
                .timeout(Duration.ofMinutes(5))
                .POST(HttpRequest.BodyPublishers.ofString(Json.encodeToString(testRequestBody)))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())

            return if (response.statusCode() == 200) {
                ConnectionTestResult(success = true, errorMessage = null)
            } else {
                val errorBody = parseErrorDetail(response.body())
                ConnectionTestResult(success = false, errorMessage = "API returned ${response.statusCode()}: $errorBody")
            }
        } catch (e: Exception) {
            return ConnectionTestResult(success = false, errorMessage = e.message ?: "Unknown error")
        }
    }

    private fun parseErrorDetail(body: String): String {
        return try {
            Json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content ?: body
        } catch (e: Exception) {
            body
        }
    }

    private fun buildRequestBody(prompt: String, systemPrompt: String): String {
        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            })
            add(buildJsonObject {
                put("role", "user")
                put("content", prompt)
            })
        }

        return Json.encodeToString(buildJsonObject {
            put("model", config.model)
            put("messages", messages)
            put("temperature", config.temperature)
            put("max_tokens", config.maxTokens)
        })
    }

    private fun buildRequest(body: String): HttpRequest {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$apiBaseUrl/chat/completions"))
            .header("Content-Type", "application/json")
            .timeout(Duration.ofMinutes(5))
            .POST(HttpRequest.BodyPublishers.ofString(body))

        // Add authorization header if API key is present
        if (!config.apiKey.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${config.apiKey}")
        }

        return builder.build()
    }

    private fun parseResponse(responseBody: String): String {
        val json = Json.parseToJsonElement(responseBody).jsonObject
        val choices = json["choices"]?.jsonArray
            ?: throw LLMException("No choices in response")

        if (choices.isEmpty()) {
            throw LLMException("Empty choices in response")
        }

        val message = choices[0].jsonObject["message"]?.jsonObject
            ?: throw LLMException("No message in response")

        return message["content"]?.jsonPrimitive?.content
            ?: throw LLMException("No content in message")
    }
}

/**
 * Result of connection test.
 */
data class ConnectionTestResult(
    val success: Boolean,
    val errorMessage: String?
)

/**
 * Exception for LLM-related errors.
 */
class LLMException(message: String, cause: Throwable? = null) : Exception(message, cause)
