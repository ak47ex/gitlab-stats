package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * ObjectBox entity for storing user quest completion data.
 */
@Entity
data class UserQuestData(
    @Id var id: Long = 0,
    @Unique val userIdQuestId: String = "", // Composite: "userId_questId"
    val userId: Long = 0,
    val questId: String = "",
    val completed: Boolean = false,
    val completedAt: Long = 0, // timestamp in milliseconds, 0 if not completed
    val progress: Double = 0.0,
    val period: String = "", // QuestPeriod name
    val lastUpdated: Long = 0 // timestamp
) {
    companion object {
        fun createCompositeId(userId: Long, questId: String): String = "${userId}_$questId"
    }
}
