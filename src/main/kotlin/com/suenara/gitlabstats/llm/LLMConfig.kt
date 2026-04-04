package com.suenara.gitlabstats.llm

/**
 * LLM configuration for different providers.
 */
data class LLMConfig(
    val provider: String,
    val apiKey: String?,
    val model: String,
    val baseUrl: String,
    val temperature: Double = 0.7,
    val maxTokens: Int = 2000
) {
    companion object {
        /**
         * Create config from JSON object.
         */
        fun fromJson(json: Map<String, Any?>): LLMConfig {
            val provider = json["provider"] as? String ?: "openai"
            val model = json["model"] as? String ?: defaultModel(provider)
            val baseUrl = (json["base_url"] as? String) ?: defaultBaseUrl(provider)
            val apiKey = (json["api_key"] as? String)?.let { resolveEnvVar(it) }

            return LLMConfig(
                provider = provider,
                apiKey = apiKey,
                model = model,
                baseUrl = baseUrl,
                temperature = (json["temperature"] as? Number)?.toDouble() ?: 0.7,
                maxTokens = (json["max_tokens"] as? Number)?.toInt() ?: 2000
            )
        }

        /**
         * Get default model for provider.
         */
        fun defaultModel(provider: String): String = when (provider.lowercase()) {
            "openai" -> "gpt-4o-mini"
            "deepseek" -> "deepseek-chat"
            "together" -> "meta-llama/Llama-3-8b-chat-hf"
            "groq" -> "llama-3.1-8b-instant"
            "ollama" -> "llama3.2"
            "lmstudio" -> "local-model"
            else -> "gpt-4o-mini"
        }

        /**
         * Get default base URL for provider.
         */
        fun defaultBaseUrl(provider: String): String = when (provider.lowercase()) {
            "openai" -> "https://api.openai.com/v1"
            "deepseek" -> "https://api.deepseek.com/v1"
            "together" -> "https://api.together.xyz/v1"
            "groq" -> "https://api.groq.com/openai/v1"
            "ollama" -> "http://localhost:11434/v1"
            "lmstudio" -> "http://localhost:1234/v1"
            else -> "https://api.openai.com/v1"
        }

        /**
         * Resolve environment variable references.
         * Supports ${VAR_NAME} syntax.
         */
        private fun resolveEnvVar(value: String): String {
            val envVarPattern = Regex("""\$\{([^}]+)}""")
            return envVarPattern.replace(value) { match ->
                val varName = match.groupValues[1]
                System.getenv(varName) ?: match.value
            }
        }
    }

    /**
     * Check if this is a local LLM (no API key needed).
     */
    fun isLocal(): Boolean = provider.lowercase() in listOf("ollama", "lmstudio")

    /**
     * Validate configuration.
     */
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (!isLocal() && apiKey.isNullOrBlank()) {
            errors.add("API key is required for provider: $provider")
        }
        if (model.isBlank()) {
            errors.add("Model is required")
        }
        return errors
    }
}
