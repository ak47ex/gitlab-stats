package com.suenara.gitlabstats.usecase.html

import com.suenara.gitlabstats.L
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared avatar-fetching helper for report generators.
 *
 * Downloads the user's avatar and inlines it as a base64 data URI so the generated HTML
 * has no external dependencies (see CLAUDE.md: no CDN, everything must be self-contained).
 * Falls back to initials on any failure (missing URL, network error, non-200 response).
 *
 * `HttpClient` is safe to share across concurrently running actions (`ActionController`
 * runs actions via `concurrentMap`) - it has no mutable per-request state.
 */
object AvatarHtml {

    // Bound of one avatar's full exchange, including the body; the header phase
    // alone is bounded by AVATAR_HEADER_TIMEOUT_SEC. Bounds one avatar - a report
    // with N stalled avatars costs up to N times this.
    private const val AVATAR_TIMEOUT_SEC = 10L

    // Bound of the avatar request's header phase.
    private const val AVATAR_HEADER_TIMEOUT_SEC = 5L

    // Number of consecutive failed avatar loads after which this process stops calling the
    // network at all and returns initials for every avatar.
    private const val AVATAR_FAILURE_THRESHOLD = 5

    // Consecutive failures are counted across the actions running in parallel; the breaker
    // is a deliberate process-lifetime switch with no timer and no half-open state. When the
    // avatar host degrades (as it does in CI), every request stalls to the full timeout, and
    // a report with dozens of players would spend many minutes waiting for avatars that
    // never load. Serving initials for the rest of the run is cheaper than that; the circuit
    // is never re-closed because a process restart is the natural place to retry.
    private val consecutiveFailures = AtomicInteger(0)
    private val circuitOpen = AtomicBoolean(false)

    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    /** Returns an `<img>` tag with the avatar inlined as base64, or [initials] on failure. */
    fun generateAvatarHtml(avatarUrl: String?, initials: String): String {
        // Initials are the first letters of a GitLab display name - user-controlled data
        // that lands in HTML attributes and (on fallback) in element text, so they are
        // escaped before any use; the callers pass the raw value.
        val safeInitials = HtmlEscaping.escapeHtml(initials)
        if (avatarUrl.isNullOrBlank() || avatarUrl == "null") {
            return safeInitials
        }
        if (circuitOpen.get()) {
            return safeInitials
        }

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(avatarUrl))
                .timeout(Duration.ofSeconds(AVATAR_HEADER_TIMEOUT_SEC))
                .GET()
                .build()

            // The whole exchange - headers and body together - is bounded by get(): a CI
            // run hung forever on an avatar whose headers arrived but whose body never
            // did, because HttpRequest.timeout() only covers the header phase and the
            // blocking send() waits for the body with no limit. On timeout the future is
            // cancelled, which aborts the exchange, and the caller gets the initials.
            // GitlabApi solves the same problem with withTimeout + runInterruptible,
            // which needs a suspend call chain; the HTML builders calling this are
            // plain blocking code, so sendAsync + get() is the matching tool here.
            val future = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
            val response = try {
                future.get(AVATAR_TIMEOUT_SEC, TimeUnit.SECONDS)
            } catch (e: TimeoutException) {
                future.cancel(true)
                recordFailure()
                return safeInitials
            } catch (e: InterruptedException) {
                // Interruption bounds the exchange too: without the cancel the body
                // would keep streaming in the shared client's executor after the
                // caller has already fallen back to the initials. The interrupt
                // status is restored so the caller's cooperative cancellation
                // survives this fallback.
                future.cancel(true)
                recordFailure()
                Thread.currentThread().interrupt()
                return safeInitials
            }

            if (response.statusCode() == 200 && response.body().isNotEmpty()) {
                recordSuccess()
                val base64 = Base64.getEncoder().encodeToString(response.body())
                val mimeType = detectMimeType(response.body())
                // The fallback goes through data-fallback + the shared handler (see
                // ReportScripts.AVATAR_FALLBACK_JS) instead of an inline onerror: an
                // inline JS string would need double-context escaping (JS inside an
                // HTML attribute), which is exactly what once broke here.
                """<img src="data:$mimeType;base64,$base64" alt="$safeInitials" data-fallback="$safeInitials"/>"""
            } else {
                recordFailure()
                safeInitials
            }
        } catch (e: Exception) {
            recordFailure()
            safeInitials
        }
    }

    // A successful load proves the host is reachable again, so the consecutive-failure
    // count restarts; an already open circuit stays open by design (see its comment).
    private fun recordSuccess() {
        consecutiveFailures.set(0)
    }

    // Any path that ends in initials counts as a failure. The open-circuit log is emitted
    // once: compareAndSet makes a single racing thread win when several hit the threshold
    // together, so the CI log gets one line instead of one per stalled avatar.
    private fun recordFailure() {
        val failures = consecutiveFailures.incrementAndGet()
        if (failures >= AVATAR_FAILURE_THRESHOLD && circuitOpen.compareAndSet(false, true)) {
            L.warn("Avatar fetching disabled for this run: $failures consecutive download failures; using initials")
        }
    }

    private fun detectMimeType(data: ByteArray): String {
        return when {
            data.size >= 8 && data[0] == 0x89.toByte() && data[1] == 0x50.toByte() -> "image/png"
            data.size >= 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg"
            data.size >= 6 && data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte() -> "image/gif"
            data.size >= 4 && data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() -> "image/webp"
            else -> "image/png"
        }
    }
}
