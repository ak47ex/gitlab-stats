package com.suenara.gitlabstats.usecase.html

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64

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

    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    /** Returns an `<img>` tag with the avatar inlined as base64, or [initials] on failure. */
    fun generateAvatarHtml(avatarUrl: String?, initials: String): String {
        if (avatarUrl.isNullOrBlank() || avatarUrl == "null") {
            return initials
        }

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(avatarUrl))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())

            if (response.statusCode() == 200 && response.body().isNotEmpty()) {
                val base64 = Base64.getEncoder().encodeToString(response.body())
                val mimeType = detectMimeType(response.body())
                """<img src="data:$mimeType;base64,$base64" alt="$initials" onerror="this.parentElement.innerText='$initials'"/>"""
            } else {
                initials
            }
        } catch (e: Exception) {
            initials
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
