package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.DatedDuration
import com.suenara.gitlabstats.model.Discussion
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Raw dated values backing the duration metrics of one reviewer within one project.
 * AggregateCrossTeamStats pools these across projects before taking the median, so a
 * user active in several projects is measured over the concatenated raw values instead
 * of an average of per-project aggregates.
 */
data class ReviewerRawMetrics(
    val datedFirstComments: List<DatedDuration>,
    val datedSelfResolveDelays: List<DatedDuration>
)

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
     *
     * Interval slices: an MR enters the timing metric of a window by the date of
     * its EARLIEST qualifying comment (the [DatedDuration] date kept per MR above).
     * An MR whose earliest comment predates a narrow window stays absent from that
     * window's timing metric even when the reviewer left later comments inside the
     * window - those later comments still count in the activity metrics
     * (e.g. datedComments), but the per-MR minimum is dated by the earliest one.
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
     * Offers one note as a "time to first comment" candidate for its author: the
     * duration from MR creation to the note, kept per MR by [FirstCommentsByMr]
     * (non-negative values only). Used by both pipelines at their note loops - the
     * formula lives here, while the guards (non-system, author not filtered out, note
     * date within the window) stay with the pipelines because their guard sets differ.
     */
    fun offerFirstComment(
        firstComments: FirstCommentsByMr,
        mrIid: Long,
        mrCreatedAt: LocalDateTime,
        noteDateTime: LocalDateTime
    ) {
        val duration = Duration.between(mrCreatedAt, noteDateTime)
        if (!duration.isNegative) {
            firstComments.offer(mrIid, noteDateTime.toLocalDate(), duration)
        }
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

    /**
     * Self-resolve delay of a thread: from the last foreign (non-author, non-system)
     * comment to the moment of resolving. Only threads resolved by their own author
     * are counted.
     *
     * Which note to read the resolved attributes from: resolved/resolved_by/resolved_at
     * in GitLab are PER-NOTE attributes, not thread attributes. Resolving a thread in
     * the GitLab UI ("Resolve thread") marks all resolvable notes of the thread at once,
     * so the resolve state is representative when read from the FIRST resolvable note:
     *     val resolveNote = notes.firstOrNull { it.resolvable } ?: notes.first()
     * There can be several resolvable notes (in diff threads GitLab marks both the
     * thread start and some replies as resolvable - see the discussions API docs), but
     * that does not matter for reading the resolve state - it is set on all of them
     * simultaneously; the fallback to the first note covers threads where GitLab did
     * not set resolvable at all.
     *
     * Counted when: resolved == true on resolveNote; resolveNote.resolvedBy?.id equals
     * the id of the FIRST note's author (the thread author); resolvedAt parses; the
     * thread has at least one foreign non-system comment (its max createdAt is used);
     * resolvedAt - lastForeignCommentAt is not negative.
     * Returns null in every other case (including unresolved and resolved-by-others
     * threads - they are excluded without a negative signal, that is the metric's spec).
     * date = resolve date (for interval filtering).
     */
    fun selfResolveDelay(discussion: Discussion): DatedDuration? {
        val notes = discussion.notes
        val firstNote = notes.firstOrNull() ?: return null

        val resolveNote = notes.firstOrNull { it.resolvable } ?: firstNote
        if (!resolveNote.resolved) return null

        val threadAuthorId = firstNote.author.id
        if (resolveNote.resolvedBy?.id != threadAuthorId) return null

        // Same parsing rule as the pipelines: ISO offset date-time, offset dropped
        // (UTC wall-clock caveat applies to these hours too).
        val resolvedAt = parseTimestamp(resolveNote.resolvedAt) ?: return null
        val lastForeignCommentAt = notes
            .filter { !it.system && it.author.id != threadAuthorId }
            .mapNotNull { parseTimestamp(it.createdAt) }
            .maxOrNull() ?: return null

        val duration = Duration.between(lastForeignCommentAt, resolvedAt)
        if (duration.isNegative) return null

        return DatedDuration(resolvedAt.toLocalDate(), duration)
    }

    private fun parseTimestamp(value: String?): LocalDateTime? {
        if (value == null) return null
        return try {
            LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME)
        } catch (e: Exception) {
            null
        }
    }
}
