package com.suenara.gitlabstats.model

import java.time.LocalDate

/**
 * Named report intervals; declaration order = tab order on the page.
 *
 * The "week" and "month" windows reproduce the former WEEK/MONTH quanta of
 * GetReviewLeaderboard.Period (the same rolling windows anchored at the report's end
 * date). The DAY and TWO_WEEKS quanta are deliberately NOT reproduced - that
 * functionality is dropped; the mechanism allows adding such windows later if anyone
 * actually misses them.
 */
enum class ReportInterval(val id: String, val title: String) {
    WEEK("week", "Неделя"),
    MONTH("month", "Месяц"),
    QUARTER("quarter", "Квартал"),
    HALF_YEAR("half-year", "Полугодие"),
    REPORT_HALF("report-half", "Отчётное полугодие"),
    ALL_TIME("all-time", "Всё время"),
    // Not part of computeIntervalWindows: used only when a report declares explicit
    // from_date/to_date (retro reports) - the page then shows a single tab with
    // exactly that window.
    CUSTOM("custom", "Период");

    companion object {
        /**
         * Sentinel start of the "all time" window - a deliberately early date instead of
         * an absent date filter. Reason: MergeRequestRepository.getAll with state=ALL and
         * NO date filters takes an early-return cache path that only serves cached
         * MERGED MRs (opened MRs would be silently lost); with explicit dates it always
         * goes through the API path, which is what "all time" must mean here.
         */
        val ALL_TIME_START: LocalDate = LocalDate.of(2000, 1, 1)
    }
}

/**
 * A concrete [start, end] window of one [ReportInterval]; both bounds inclusive.
 */
data class IntervalWindow(
    val interval: ReportInterval,
    val start: LocalDate,
    val end: LocalDate
)
