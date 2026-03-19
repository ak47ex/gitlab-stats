package com.suenara.gitlabstats.usecase

import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class WriteCommitStatsToFile {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(fileName: String, stats: Collection<GetCommitStats.AuthorCommitStats>, date: LocalDate = LocalDate.now()) {
        val current = date.format(dateFormatter)
        val file = file(fileName, current)

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            stats.forEachIndexed { index, (authorName, authorEmail, commits, additions, deletions, total) ->
                writer.appendLine("${index + 1},$authorName,$authorEmail,$commits,$additions,$deletions,$total")
            }
        }
    }

    private fun file(filename: String, date: String) = File("commits/$date $filename.csv").apply {
        parentFile.mkdirs()
    }

    companion object {
        private const val HEADER = "position,author_name,author_email,commits,additions,deletions,total"
    }
}
