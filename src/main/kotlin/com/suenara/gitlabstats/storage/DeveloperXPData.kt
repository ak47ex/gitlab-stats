package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * ObjectBox entity for storing developer XP data.
 * Allows persisting XP between runs and tracking progression over time.
 */
@Entity
data class DeveloperXPData(
    @Id(assignable = true) var id: Long = 0,
    @Unique val userId: Long = 0,
    val username: String = "",
    val name: String = "",
    val xp: Long = 0,
    val level: Int = 1,
    val lastCalculated: Long = 0, // timestamp in milliseconds
    // Breakdown stored as JSON for flexibility
    val mrMergedXp: Long = 0,
    val locAddedXp: Long = 0,
    val locDeletedXp: Long = 0,
    val threadsReceivedPenalty: Long = 0,
    val qualityBonus: Long = 0,
    val streakBonus: Long = 0,
    val approvesXp: Long = 0,
    val threadsXp: Long = 0,
    val commentsXp: Long = 0,
    val streak: Int = 0,
    val maxStreak: Int = 0
)
