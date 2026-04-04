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
 * Ollama client for local LLM inference.
 * Supports both Ollama native API and OpenAI-compatible mode.
 */
class OllamaClient(
    private val config: LLMConfig
) : LLMClient {

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .build()

    override val providerName: String = "ollama"

    // Use OpenAI-compatible endpoint if the base URL ends with /v1
    private val useOpenAICompatible: Boolean = config.baseUrl.endsWith("/v1")

    override suspend fun complete(prompt: String, systemPrompt: String): String {
        return if (useOpenAICompatible) {
            completeOpenAI(prompt, systemPrompt)
        } else {
            completeNative(prompt, systemPrompt)
        }
    }

    /**
     * Use OpenAI-compatible API endpoint.
     */
    private suspend fun completeOpenAI(prompt: String, systemPrompt: String): String {
        val client = OpenAICompatibleClient(config)
        return client.complete(prompt, systemPrompt)
    }

    /**
     * Use native Ollama API endpoint.
     */
    private suspend fun completeNative(prompt: String, systemPrompt: String): String {
        val requestBody = buildNativeRequestBody(prompt, systemPrompt)
        val request = buildNativeRequest(requestBody)

        return withContext(Dispatchers.IO) {
            try {
                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())

                if (response.statusCode() != 200) {
                    L.error("Ollama API error: ${response.statusCode()} - ${response.body()}")
                    throw LLMException("Ollama request failed with status ${response.statusCode()}")
                }

                parseNativeResponse(response.body())
            } catch (e: LLMException) {
                throw e
            } catch (e: Exception) {
                L.error("Ollama request failed", e)
                throw LLMException("Ollama request failed: ${e.message}", e)
            }
        }
    }

    private fun buildNativeRequestBody(prompt: String, systemPrompt: String): String {
        return Json.encodeToString(buildJsonObject {
            put("model", config.model)
            put("system", systemPrompt)
            put("prompt", prompt)
            put("stream", false)
            putJsonObject("options") {
                put("temperature", config.temperature)
                put("num_predict", config.maxTokens)
            }
        })
    }

    private fun buildNativeRequest(body: String): HttpRequest {
        val baseUrl = config.baseUrl.removeSuffix("/v1").removeSuffix("/")
        return HttpRequest.newBuilder()
            .uri(URI.create("$baseUrl/api/generate"))
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(300)) // Longer timeout for local models
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
    }

    private fun parseNativeResponse(responseBody: String): String {
        val json = Json.parseToJsonElement(responseBody).jsonObject
        return json["response"]?.jsonPrimitive?.content
            ?: throw LLMException("No response in Ollama output")
    }

    /**
     * Check if Ollama is running locally.
     */
    suspend fun isAvailable(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val baseUrl = config.baseUrl.removeSuffix("/v1").removeSuffix("/")
                val request = HttpRequest.newBuilder()
                    .uri(URI.create("$baseUrl/api/tags"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build()

                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                response.statusCode() == 200
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * Test connection with detailed result.
     */
    suspend fun testConnectionWithDetails(): ConnectionTestResult {
        return withContext(Dispatchers.IO) {
            try {
                val baseUrl = config.baseUrl.removeSuffix("/v1").removeSuffix("/")
                val request = HttpRequest.newBuilder()
                    .uri(URI.create("$baseUrl/api/tags"))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build()

                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() == 200) {
                    ConnectionTestResult(success = true, errorMessage = null)
                } else {
                    ConnectionTestResult(success = false, errorMessage = "Ollama returned status ${response.statusCode()}")
                }
            } catch (e: Exception) {
                ConnectionTestResult(success = false, errorMessage = "Cannot connect to Ollama: ${e.message}")
            }
        }
    }

    /**
     * List available models.
     */
    suspend fun listModels(): List<String> {
        return withContext(Dispatchers.IO) {
            try {
                val baseUrl = config.baseUrl.removeSuffix("/v1").removeSuffix("/")
                val request = HttpRequest.newBuilder()
                    .uri(URI.create("$baseUrl/api/tags"))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build()

                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() != 200) return@withContext emptyList()

                val json = Json.parseToJsonElement(response.body()).jsonObject
                json["models"]?.jsonArray?.mapNotNull { model ->
                    model.jsonObject["name"]?.jsonPrimitive?.content
                } ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}
