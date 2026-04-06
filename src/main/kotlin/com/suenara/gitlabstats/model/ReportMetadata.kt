package com.suenara.gitlabstats.model

import java.time.Instant
import java.time.LocalDate

/**
 * Report category for grouping and navigation.
 */
enum class ReportCategory {
    LEADERBOARD,
    USER_STATS,
    GAMIFICATION,
    CROSS_TEAM,
    LLM_REPORT,
    OTHER
}

/**
 * Date range for report filtering.
 */
data class DateRange(
    val start: LocalDate,
    val end: LocalDate
)

/**
 * Metadata for a generated report.
 * Used for site navigation and cross-team aggregation.
 */
data class ReportMetadata(
    val id: String,                        // UUID
    val name: String,                      // Display name from action
    val actionType: String,                // "generate_review_leaderboard", etc.
    val outputFileName: String,            // "leaderboard-q1" (without extension)
    val projectIds: List<Long>,            // Projects included in this report
    val projectNames: Map<Long, String>,   // Project ID -> display name
    val dateRange: DateRange?,             // Date range if applicable
    val generatedAt: Instant,              // When the report was generated
    val category: ReportCategory,
    val excludeUsers: Set<String> = emptySet()
) {
    /**
     * Get the primary project name (first project or "Multiple Projects" for cross-team).
     */
    val primaryProjectName: String
        get() = if (projectNames.size == 1) {
            projectNames.values.first()
        } else if (projectNames.isEmpty()) {
            "Unknown Project"
        } else {
            "Multiple Projects"
        }

    /**
     * Check if this is a cross-team report.
     */
    val isCrossTeam: Boolean
        get() = category == ReportCategory.CROSS_TEAM || projectIds.size > 1

    /**
     * Get the HTML file path relative to reports directory.
     */
    val htmlFilePath: String
        get() = "$outputFileName.html"

    /**
     * Get the CSV file path relative to summary directory.
     */
    val csvFilePath: String
        get() = "$outputFileName.csv"
}

/**
 * Registry file structure for JSON serialization.
 */
data class ReportRegistryData(
    val reports: List<ReportMetadata>,
    val version: Int = 1,
    val lastUpdated: Instant = Instant.now()
)
