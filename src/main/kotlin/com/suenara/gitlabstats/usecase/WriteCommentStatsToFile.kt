package com.suenara.gitlabstats.usecase

import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class WriteCommentStatsToFile {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(fileName: String, stats: Collection<GetCommentsStats.CommentStats>, date: LocalDate = LocalDate.now()) {
        val current = date.format(dateFormatter)
        val file = file(fileName, current)

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            stats.forEachIndexed { index, (user, commentsCount) ->
                writer.appendLine("${index + 1},${user.username},${user.name},$commentsCount")
            }
        }
    }

    private fun file(filename: String, date: String) = File("comments/$date $filename.csv").apply {
        parentFile.mkdirs()
    }

    companion object {
        private const val HEADER = "position,username,name,comments_count"
    }
}
