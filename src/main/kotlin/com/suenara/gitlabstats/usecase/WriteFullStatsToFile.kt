package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.util.ZoneClassifier
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

class WriteFullStatsToFile {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(
        fileName: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        date: LocalDate = LocalDate.now(),
        zoneNames: List<String> = ZoneClassifier.DEFAULT_ZONE_NAMES,
        zoneMultipliers: List<Double> = ZoneClassifier.DEFAULT_MEDIAN_MULTIPLIERS
    ) {
        val current = date.format(dateFormatter)
        val file = File("summary/$current $fileName.csv")
        file.parentFile.mkdirs()

        val statsList = stats.toList()
        val zones = ZoneClassifier.classify(statsList.map { it.score.toDouble() }, zoneNames, zoneMultipliers)

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            statsList.forEachIndexed { index, stat ->
                val avgLifetimeDays = if (stat.avgMrLifetimeHours > 0) {
                    String.format(Locale.US, "%.1f", stat.avgMrLifetimeHours / 24.0)
                } else "-"
                writer.appendLine("${index + 1},${escapeCsv(stat.user.name)},${escapeCsv(stat.user.username)},${stat.mrOpened},${stat.mrMerged},${stat.mrClosed},${stat.mrTotal},${stat.threads},${stat.threadsOnOthersMr},${stat.threadsReceivedOnMr},${stat.comments},${stat.approves},${stat.filesChanged},${stat.locAdded},${stat.locDeleted},${stat.locTotal},$avgLifetimeDays,${String.format(Locale.US, "%.1f", stat.qualityScore)},${stat.score},${escapeCsv(zones[index])}")
            }
        }
    }

    private fun escapeCsv(value: String): String {
        // Formula injection guard: a leading =, +, -, @, TAB or CR makes spreadsheet
        // apps interpret the cell as a formula; a leading apostrophe defuses it
        // (quoting alone does not help - Excel evaluates quoted cells too). td-002
        // tracks the remaining CSV writers.
        val guarded = if (value.isNotEmpty() && value.first() in "=+-@\t\r") "'$value" else value
        return if (guarded.contains(",") || guarded.contains("\"") || guarded.contains("\n")) {
            "\"${guarded.replace("\"", "\"\"")}\""
        } else {
            guarded
        }
    }

    companion object {
        private const val HEADER = "position,name,username,mr_opened,mr_merged,mr_closed,mr_total,threads,threads_on_others,threads_received,comments,approves,files_changed,loc_added,loc_deleted,loc_total,avg_lifetime_days,quality,score,zone"
    }
}
