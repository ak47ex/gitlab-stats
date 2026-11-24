package com.suenara.gitlabstats.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlin.math.max

/**
 * Rate limiter for API requests using a simple delay-based approach.
 * Ensures requests are spaced out to prevent hitting API rate limits.
 *
 * @param requestsPerSecond Maximum number of requests allowed per second (default: 10)
 */
class RateLimiter(private val requestsPerSecond: Int = 10) {
    private val semaphore = Semaphore(requestsPerSecond)
    private val delayMs = max(1000L / requestsPerSecond, 1L)

    /**
     * Executes the given block with rate limiting.
     * Uses a semaphore to limit concurrent requests and adds a pacing delay
     * after each request to space them out.
     */
    suspend fun <T> withLimit(block: suspend () -> T): T {
        semaphore.acquire()
        val result = try {
            block()
        } finally {
            // Release before the pacing delay below: the delay is a suspension point,
            // and a coroutine cancelled inside it must not leak the permit forever.
            semaphore.release()
        }
        // Pacing delay outside the permit section: throttles the caller's request
        // loop while the permit is already available to other coroutines.
        delay(delayMs)
        return result
    }
}
