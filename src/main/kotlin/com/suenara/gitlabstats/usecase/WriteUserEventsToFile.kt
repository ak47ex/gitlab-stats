package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.UserEvent
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class WriteUserEventsToFile {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")

    suspend operator fun invoke(fileName: String, user: com.suenara.gitlabstats.model.User, events: List<UserEvent>, date: LocalDate = LocalDate.now()) {
        val current = date.format(dateFormatter)
        val file = file(fileName, current)

        file.bufferedWriter().use { writer ->
            writer.appendLine(HEADER)
            events.forEach { event ->
                writer.appendLine("${event.createdAt},${event.actionName},${event.targetType ?: ""},${event.targetTitle ?: ""},${event.id}")
            }
        }
    }

    private fun file(filename: String, date: String) = File("user_events/$date $filename.csv").apply {
        parentFile.mkdirs()
    }

    companion object {
        private const val HEADER = "created_at,action,target_type,target_title,event_id"
    }
}
