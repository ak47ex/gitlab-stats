package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.IntervalWindow
import com.suenara.gitlabstats.model.ReportInterval
import java.time.LocalDate

/**
 * Computes the interval windows shown as in-page tabs of a report.
 * All windows are inclusive and rolling-anchored at [anchor] (= to_date of the report,
 * or today when the report is generated undated). The only calendar (non-rolling)
 * window is the report half-year: H1 (Jan 1 - Jun 30) or H2 (Jul 1 - Dec 31) of the
 * anchor's year. There is no future data, so every window's effective end is the
 * anchor itself.
 */
object ReportIntervals {

    fun computeIntervalWindows(anchor: LocalDate): List<IntervalWindow> = listOf(
        IntervalWindow(ReportInterval.WEEK, anchor.minusDays(6), anchor),        // 7 days
        IntervalWindow(ReportInterval.MONTH, anchor.minusDays(29), anchor),      // 30 days, as former Period.MONTH
        IntervalWindow(ReportInterval.QUARTER, anchor.minusDays(89), anchor),    // 90 days
        IntervalWindow(ReportInterval.HALF_YEAR, anchor.minusDays(181), anchor), // 182 days
        reportHalfWindow(anchor),
        IntervalWindow(ReportInterval.ALL_TIME, ReportInterval.ALL_TIME_START, anchor),
    )

    private fun reportHalfWindow(anchor: LocalDate): IntervalWindow {
        val start = if (anchor.monthValue <= 6) {
            LocalDate.of(anchor.year, 1, 1)
        } else {
            LocalDate.of(anchor.year, 7, 1)
        }
        // The half's calendar end (Jun 30 / Dec 31) is in the future relative to the
        // anchor whenever the half is still running - clamp to the anchor.
        val calendarEnd = if (anchor.monthValue <= 6) {
            LocalDate.of(anchor.year, 6, 30)
        } else {
            LocalDate.of(anchor.year, 12, 31)
        }
        return IntervalWindow(ReportInterval.REPORT_HALF, start, minOf(calendarEnd, anchor))
    }

    /**
     * The default (initially active) window of a report: "month" when present, the
     * first window otherwise (retro reports carry a single CUSTOM window).
     */
    fun defaultWindow(windows: List<IntervalWindow>): IntervalWindow =
        windows.firstOrNull { it.interval == ReportInterval.MONTH } ?: windows.first()

    /**
     * The default (initially active) item of a slice list - the one whose window is
     * [defaultWindow] of the list. Windows are compared structurally (`==`) on purpose:
     * a data class with an enum field cannot have two different windows compare equal,
     * while identity is not part of the defaultWindow contract.
     */
    fun <T> defaultSlice(slices: List<T>, windowOf: (T) -> IntervalWindow): T {
        val window = defaultWindow(slices.map(windowOf))
        return slices.first { windowOf(it) == window }
    }

    /**
     * Windows for a report declaration: ANY explicitly declared date bound ([fromDate]
     * or [toDate]) means a retro report with a single CUSTOM window covering exactly
     * the requested range. A missing bound stays open: start falls back to the
     * all-time sentinel (see [ReportInterval.ALL_TIME_START]), end to today. Without
     * any dates the report gets the six standard in-page intervals.
     */
    fun windowsFor(fromDate: String?, toDate: String?): List<IntervalWindow> =
        if (fromDate != null || toDate != null) {
            listOf(
                IntervalWindow(
                    interval = ReportInterval.CUSTOM,
                    start = fromDate?.let(LocalDate::parse) ?: ReportInterval.ALL_TIME_START,
                    end = toDate?.let(LocalDate::parse) ?: LocalDate.now()
                )
            )
        } else {
            computeIntervalWindows(LocalDate.now())
        }
}
