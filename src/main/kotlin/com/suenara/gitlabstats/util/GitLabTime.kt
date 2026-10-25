package com.suenara.gitlabstats.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Wall-clock parsing rule for GitLab timestamps (notes, MRs, approvals) in the report
 * pipelines (GetReviewLeaderboard, AggregateCrossTeamStats, ReviewerMetrics).
 *
 * Known exceptions: the storage layer (MergeRequestLocalSource) intentionally keeps
 * its own epoch-millis parsing for ObjectBox (instant semantics); GetFullUserStats and
 * WriteMergeRequestsToFile still parse locally - see td-027 for migrating them.
 *
 * [parseDateTime] keeps the wall-clock value of the API response and DISCARDS the
 * offset (GitLab answers in UTC, "...Z" suffix) - so every "hour" derived from these
 * values is a UTC hour, not a local one. That is consistent with how the report
 * pipelines treat timestamps, but worth knowing when reading hour-based metrics
 * (late-night windows, streaks, resolve delays).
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

    /** Parses an ISO offset date-time into a [java.time.LocalDate]; null on any failure. */
    fun parseDate(value: String?): LocalDate? = parseDateTime(value)?.toLocalDate()
}
