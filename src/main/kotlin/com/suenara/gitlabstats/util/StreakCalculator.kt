package com.suenara.gitlabstats.util

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Calculates streak with weekend handling.
 * Weekends (Saturday/Sunday) do not break streaks.
 */
object StreakCalculator {

    /**
     * Calculate the current streak ending at periodEnd.
     * A streak is broken only by missing activity on a weekday.
     *
     * The streak counts backwards from periodEnd, looking for consecutive
     * active weekdays. Weekends are skipped (they don't break or add to streak).
     *
     * @param dailyActivity Map of dates to activity count
     * @param periodEnd The end date to calculate streak from (looking backwards)
     * @return The length of the current streak
     */
    fun calculateCurrentStreak(
        dailyActivity: Map<LocalDate, Int>,
        periodEnd: LocalDate
    ): Int {
        if (dailyActivity.isEmpty()) return 0

        var streak = 0
        var currentDate = periodEnd
        var foundFirstActiveDay = false

        // Start from periodEnd and go backwards
        while (true) {
            val dayOfWeek = currentDate.dayOfWeek

            // Check if this is a weekend - weekends don't count for or against streak
            if (dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY) {
                // But only skip if we haven't found the first active day yet
                // OR if there's activity on the weekend
                val weekendActivity = dailyActivity[currentDate] ?: 0
                if (weekendActivity == 0 && !foundFirstActiveDay) {
                    currentDate = currentDate.minusDays(1)
                    continue
                }
            }

            // Check if we have activity for this day
            val activity = dailyActivity[currentDate] ?: 0

            if (activity > 0) {
                streak++
                foundFirstActiveDay = true
                currentDate = currentDate.minusDays(1)
            } else if (dayOfWeek != DayOfWeek.SATURDAY && dayOfWeek != DayOfWeek.SUNDAY) {
                // No activity on a weekday
                if (foundFirstActiveDay) {
                    // Streak is broken - we had activity before but not today
                    break
                } else {
                    // Haven't found first active day yet, keep looking
                    currentDate = currentDate.minusDays(1)
                }
            } else {
                // Weekend with no activity - skip
                currentDate = currentDate.minusDays(1)
            }

            // Safety check - don't go infinitely back (max 1 year)
            if (streak > 250 || ChronoUnit.DAYS.between(currentDate, periodEnd) > 365) break
        }

        return streak
    }

    /**
     * Calculate the maximum streak during the period.
     *
     * @param dailyActivity Map of dates to activity count
     * @return The maximum streak length
     */
    fun calculateMaxStreak(dailyActivity: Map<LocalDate, Int>): Int {
        if (dailyActivity.isEmpty()) return 0

        // Get active dates (dates with any activity)
        val activeDates = dailyActivity.filter { it.value > 0 }.keys.sorted()
        if (activeDates.isEmpty()) return 0

        var maxStreak = 0
        var currentStreak = 0
        var lastActiveDate: LocalDate? = null

        // Iterate through all active dates in order
        for (activeDate in activeDates) {
            if (lastActiveDate == null) {
                // First active date
                currentStreak = 1
            } else {
                // Check if this continues the streak
                val daysDiff = ChronoUnit.DAYS.between(lastActiveDate, activeDate)

                when {
                    daysDiff == 1L -> {
                        // Consecutive day
                        currentStreak++
                    }
                    daysDiff == 2L && spansWeekend(lastActiveDate, activeDate) -> {
                        // Skipped a weekend (e.g., Fri -> Mon)
                        currentStreak++
                    }
                    daysDiff == 3L && spansLongWeekend(lastActiveDate, activeDate) -> {
                        // Skipped a long weekend (e.g., Thu -> Mon)
                        currentStreak++
                    }
                    else -> {
                        // Gap too large - streak broken, start new
                        currentStreak = 1
                    }
                }
            }

            lastActiveDate = activeDate
            maxStreak = maxOf(maxStreak, currentStreak)
        }

        return maxStreak
    }

    /**
     * Check if the gap between two dates spans exactly a weekend.
     * E.g., Friday to Monday (skips Sat, Sun)
     */
    private fun spansWeekend(date1: LocalDate, date2: LocalDate): Boolean {
        val day1 = date1.dayOfWeek
        val day2 = date2.dayOfWeek

        // Fri -> Mon (skips Sat, Sun)
        return day1 == DayOfWeek.FRIDAY && day2 == DayOfWeek.MONDAY
    }

    /**
     * Check if the gap between two dates spans a long weekend (3+ days).
     * E.g., Thursday to Monday, or Friday to Tuesday
     */
    private fun spansLongWeekend(date1: LocalDate, date2: LocalDate): Boolean {
        val day1 = date1.dayOfWeek
        val day2 = date2.dayOfWeek

        // Thu -> Mon or Fri -> Tue
        return (day1 == DayOfWeek.THURSDAY && day2 == DayOfWeek.MONDAY) ||
               (day1 == DayOfWeek.FRIDAY && day2 == DayOfWeek.TUESDAY)
    }
}
