package com.suenara.gitlabstats.llm

/**
 * LLM client interface for generating text completions.
 */
interface LLMClient {
    /**
     * Generate a completion for the given prompt.
     *
     * @param prompt The user prompt with data and question
     * @param systemPrompt The system prompt defining the LLM's role
     * @return Generated text response
     */
    suspend fun complete(prompt: String, systemPrompt: String): String

    /**
     * Get the provider name for logging.
     */
    val providerName: String
}
