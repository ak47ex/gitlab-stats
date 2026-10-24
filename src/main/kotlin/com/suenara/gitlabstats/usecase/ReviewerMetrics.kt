package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.DatedDuration
import java.time.Duration
import java.time.LocalDate

/**
 * Common reviewer-metric formulas for GetReviewLeaderboard and AggregateCrossTeamStats.
 * Kept in one place so the two pipelines cannot drift apart on semantics
 * (see the firstCommentTimes drift that existed before this refactor).
 */
object ReviewerMetrics {

    /**
     * Minimal "time to first comment" duration per MR.
     * A candidate is any non-system comment by the reviewer (thread start, individual
     * note or a reply inside someone else's thread); the minimum is kept per MR.
     * MR iids are unique within one project (both pipelines process one project at a time).
     *
     * Caveat: only notes that reach the insertion point become candidates - the
     * pipeline guards (non-system, author not filtered out, note date within the
     * master window; a thread branch adds its own guards) cut off some comments
     * (e.g. notes outside a retro-report window). In the default all-time scenario
     * this matches the existing pipeline behaviour.
     */
    class FirstCommentsByMr {
        private val minByMr = mutableMapOf<Long, DatedDuration>()

        /** Offers a candidate duration for [mrIid]; keeps the minimum per MR. */
        fun offer(mrIid: Long, date: LocalDate, duration: Duration) {
            val current = minByMr[mrIid]
            if (current == null || duration < current.duration) {
                minByMr[mrIid] = DatedDuration(date, duration)
            }
        }

        /** One value per MR (its earliest qualifying comment). */
        fun toList(): List<DatedDuration> = minByMr.values.toList()
    }

    /**
     * Median of the durations, null for an empty list. The median (not the mean) is the
     * agreed aggregate for these metrics: the distributions have a long tail (vacations,
     * weekends, a thread forgotten for a week) that drags the mean, while the median
     * honestly answers "typical speed". Raw values stay in dated lists, so switching
     * the aggregate later is trivial.
     */
    fun medianDuration(durations: List<Duration>): Duration? {
        if (durations.isEmpty()) return null
        val sortedMillis = durations.map { it.toMillis() }.sorted()
        val mid = sortedMillis.size / 2
        val medianMillis = if (sortedMillis.size % 2 == 1) {
            sortedMillis[mid]
        } else {
            (sortedMillis[mid - 1] + sortedMillis[mid]) / 2
        }
        return Duration.ofMillis(medianMillis)
    }
}
