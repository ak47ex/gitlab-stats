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
     *
     * The pacing delay runs while the permit is still held, so the aggregate
     * request rate is capped at permits / (rtt + delayMs) rather than growing
     * with the number of concurrent callers. The delay runs on the successful
     * path only; when the block throws, pacing is left to the caller's retry
     * backoff.
     */
    suspend fun <T> withLimit(block: suspend () -> T): T {
        semaphore.acquire()
        return try {
            val result = block()
            delay(delayMs)
            result
        } finally {
            // Release in finally: a coroutine cancelled during block() or the
            // pacing delay above must not leak the permit forever.
            semaphore.release()
        }
    }
}
