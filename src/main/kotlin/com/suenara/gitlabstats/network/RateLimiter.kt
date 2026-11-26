package com.suenara.gitlabstats.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlin.math.max

/**
 * Rate limiter for API requests. Caps the number of concurrent in-flight
 * requests with a semaphore and paces each caller by an extra delay held
 * under the permit.
 *
 * @param permits Number of concurrent request permits (default: 30). This is a
 *   concurrency cap, not a hard requests-per-second cap: the aggregate rate is
 *   permits / (rtt + delayMs) and depends on round-trip time. At the CI
 *   round-trip of ~400 ms that is about 69 requests per second, which keeps a
 *   cold full run inside the 5-hour CI limit (at 10 permits the same run was
 *   capped at ~20/s and took ~5.4 hours). The rate rises as rtt falls, so it is
 *   not guaranteed to stay below any specific server limit; check the target
 *   instance's limit if it has rate limiting enabled.
 */
class RateLimiter(private val permits: Int = 30) {
    private val semaphore = Semaphore(permits)
    private val delayMs = max(1000L / permits, 1L)

    /**
     * Executes the given block with rate limiting.
     * Uses a semaphore to limit concurrent requests and adds a pacing delay
     * after each request to space them out.
     *
     * The pacing delay runs while the permit is still held, so it counts
     * against the permit rather than letting the request rate grow with the
     * number of concurrent callers. The delay runs on the successful path
     * only; when the block throws, pacing is left to the caller's retry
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
