package com.suenara.gitlabstats.util

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Single app-wide parsing rule for GitLab timestamps (notes, MRs, approvals).
 *
 * [parseDateTime] keeps the wall-clock value of the API response and DISCARDS the
 * offset (GitLab answers in UTC, "...Z" suffix) - so every "hour" derived from these
 * values is a UTC hour, not a local one. That is consistent with how the whole app
 * treats timestamps, but worth knowing when reading hour-based metrics (late-night
 * windows, streaks, resolve delays). Formerly triplicated as private parseDateTime /
 * parseTimestamp copies in GetReviewLeaderboard, AggregateCrossTeamStats and
 * ReviewerMetrics.
 */
object GitLabTime {

    private val formatter = DateTimeFormatter.ISO_DATE_TIME

    /** Parses an ISO offset date-time into a wall-clock [LocalDateTime]; null on any failure. */
    fun parseDateTime(value: String?): LocalDateTime? {
        if (value == null) return null
        return try {
            LocalDateTime.parse(value, formatter)
        } catch (e: Exception) {
            null
        }
    }
}
