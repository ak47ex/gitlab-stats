package com.suenara.gitlabstats.usecase

import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

class WriteFullStatsToFile {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(
        fileName: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        date: LocalDate = LocalDate.now()
    ) {
        val current = date.format(dateFormatter)
        val file = File("summary/$current $fileName.csv")
        file.parentFile.mkdirs()

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            stats.forEachIndexed { index, stat ->
                val avgLifetimeDays = if (stat.avgMrLifetimeHours > 0) {
                    String.format(Locale.US, "%.1f", stat.avgMrLifetimeHours / 24.0)
                } else "-"
                writer.appendLine("${index + 1},${escapeCsv(stat.user.name)},${escapeCsv(stat.user.username)},${stat.mrOpened},${stat.mrMerged},${stat.mrClosed},${stat.mrTotal},${stat.threads},${stat.threadsOnOthersMr},${stat.threadsReceivedOnMr},${stat.comments},${stat.approves},${stat.filesChanged},${stat.locAdded},${stat.locDeleted},${stat.locTotal},$avgLifetimeDays,${String.format(Locale.US, "%.1f", stat.qualityScore)},${stat.score}")
            }
        }
    }

    private fun escapeCsv(value: String): String {
        return if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    companion object {
        private const val HEADER = "position,name,username,mr_opened,mr_merged,mr_closed,mr_total,threads,threads_on_others,threads_received,comments,approves,files_changed,loc_added,loc_deleted,loc_total,avg_lifetime_days,quality,score"
    }
}
