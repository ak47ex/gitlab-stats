package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.ReviewLeaderboardEntry
import com.suenara.gitlabstats.util.ZoneClassifier
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Writes leaderboard results to CSV file.
 *
 * Takes the entries of one interval slice (the default "month" tab of the page), not
 * the whole result: the CSV mirrors what the report shows by default, and nothing
 * downstream reads these files (reports are write-only artifacts).
 */
class WriteLeaderboardToFile {

    operator fun invoke(
        fileName: String,
        entries: List<ReviewLeaderboardEntry>,
        zoneNames: List<String> = ZoneClassifier.DEFAULT_ZONE_NAMES,
        zoneMultipliers: List<Double> = ZoneClassifier.DEFAULT_MEDIAN_MULTIPLIERS
    ) {
        val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val date = LocalDate.now().format(dateFormatter)

        val dir = File("summary")
        dir.mkdirs()

        val file = File(dir, "$date $fileName.csv")

        val zones = ZoneClassifier.classify(entries.map { it.engagementScore }, zoneNames, zoneMultipliers)

        val content = buildString {
            // Header
            appendLine("Позиция,Username,Имя,Engagement Score,Аппрувы,Треды,Комменты,MR Coverage %,Author Diversity %,Качество,Текущий Streak,Макс. Streak,Медиана до 1-го коммента,Медиана резолва своих тредов,Достижения,Зона")

            // Data rows
            entries.forEachIndexed { index, entry ->
                val badges = entry.badges.joinToString("; ") { "${it.displayIcon} ${it.displayText}" }
                val medianTime = entry.medianTimeToFirstComment?.let { formatDuration(it) } ?: "н/д"
                val selfResolveTime = entry.medianSelfResolveTime?.let { formatDuration(it) } ?: "н/д"
                val quality = if (entry.reviewQuality > 0) String.format("%.2f", entry.reviewQuality) else "н/д"

                // All quoted fields go through escapeCsv: a display name containing a
                // double quote would otherwise terminate the field early and break the row.
                appendLine(
                    "${entry.position}," +
                    "\"${escapeCsv(entry.user.username)}\"," +
                    "\"${escapeCsv(entry.user.name)}\"," +
                    "${String.format("%.0f", entry.engagementScore)}," +
                    "${entry.stats.approves}," +
                    "${entry.stats.threads}," +
                    "${entry.stats.comments}," +
                    "${String.format("%.1f", entry.mrCoverage)}," +
                    "${String.format("%.1f", entry.authorDiversity)}," +
                    "$quality," +
                    "${entry.streak}," +
                    "${entry.maxStreak}," +
                    "$medianTime," +
                    "$selfResolveTime," +
                    "\"${escapeCsv(badges)}\"," +
                    "\"${escapeCsv(zones.getOrElse(index) { "-" })}\""
                )
            }
        }

        file.writeText(content)
    }

    private fun escapeCsv(value: String): String {
        // Formula injection guard: a leading =, +, -, @, TAB or CR makes spreadsheet
        // apps interpret the cell as a formula; a leading apostrophe defuses it
        // (quoting alone does not help - Excel evaluates quoted cells too). td-002
        // tracks the remaining CSV writers.
        val guarded = if (value.isNotEmpty() && value.first() in "=+-@\t\r") "'$value" else value
        return guarded.replace("\"", "\"\"")
    }

    private fun formatDuration(duration: java.time.Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч ${duration.toMinutes() % 60}м"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
    }
}
