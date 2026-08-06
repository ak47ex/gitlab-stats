package com.suenara.gitlabstats.usecase.html

import java.time.Duration

/** Shared human-readable formatting helpers for report generators. */
object HtmlFormatting {

    /** Formats a duration as e.g. "45м", "3ч", "2д 5ч". */
    fun formatDuration(duration: Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
    }
}
