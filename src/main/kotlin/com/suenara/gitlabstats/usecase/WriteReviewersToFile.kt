package com.suenara.gitlabstats.usecase

import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

class WriteReviewersToFile() {

    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(fileName: String, reviewers: Collection<GetReviewersInfo.ReviewerInfo>, date: LocalDate = LocalDate.now()) {
        val previousRecord = readBefore(fileName)
        val current = date.format(dateFormatter)
        val file = file(fileName, current)

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            reviewers.forEachIndexed { index, (reviewed, user) ->
                val previous = previousRecord[user.username]
                val indexChange = (previous?.position?.let { index + 1 - it } ?: 0).let {
                    when {
                        it < 0 -> "↑${it.absoluteValue}"
                        it > 0 -> "↓$it"
                        else -> "-"
                    }
                }
                val reviewedChange = (reviewed.toInt() - (previous?.reviewed ?: 0)).let {
                    if (it > 0) "+$it" else "$it"
                }
                writer.appendLine("${index + 1},$indexChange,$reviewed,$reviewedChange,${user.username},${user.name}")
            }
        }
    }

    private suspend fun readBefore(fileName: String): Map<String, Line> {
        val previous = (1..100L).firstNotNullOfOrNull { days ->
            val date = LocalDate.now().minusDays(days).format(dateFormatter)
            file(fileName, date).takeIf(File::exists)
        }

        val result = mutableMapOf<String, Line>()
        var isHeaderSkipped = false
        previous?.forEachLine {
            if (!isHeaderSkipped) {
                isHeaderSkipped = true
                return@forEachLine
            }
            val splitted = it.split(',')
            val line = Line(
                position = splitted[0].toInt(),
                reviewed = splitted[2].toInt(),
                username = splitted[4],
                name = splitted[5],
            )
            result[splitted[4]] = line
        }
        return result
    }

    private fun file(filename: String, date: String) = File("reviewers/$date $filename.csv").apply {
        parentFile.mkdirs()
    }

    private data class Line(
        val position: Int,
        val reviewed: Int,
        val username: String,
        val name: String
    )

    companion object {
        private const val HEADER = "position,position change,reviewed,reviewed change,username,name"
    }
}