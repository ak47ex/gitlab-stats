package com.suenara.gitlabstats.storage

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.DateRange
import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.model.ReportMetadata
import com.suenara.gitlabstats.model.ReportRegistryData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry for storing report metadata.
 * Supports concurrent registration from parallel actions.
 */
class ReportRegistry {
    private val reports = ConcurrentHashMap<String, ReportMetadata>()

    /**
     * Register a new report.
     * Thread-safe.
     */
    fun register(metadata: ReportMetadata) {
        reports[metadata.id] = metadata
        L.info("Registered report: ${metadata.name} (${metadata.actionType})")
    }

    /**
     * Register a report with automatic ID generation.
     */
    fun register(
        name: String,
        actionType: String,
        outputFileName: String,
        projectIds: List<Long>,
        projectNames: Map<Long, String>,
        dateRange: DateRange?,
        category: ReportCategory,
        excludeUsers: Set<String> = emptySet()
    ): ReportMetadata {
        val metadata = ReportMetadata(
            id = UUID.randomUUID().toString(),
            name = name,
            actionType = actionType,
            outputFileName = outputFileName,
            projectIds = projectIds,
            projectNames = projectNames,
            dateRange = dateRange,
            generatedAt = Instant.now(),
            category = category,
            excludeUsers = excludeUsers
        )
        register(metadata)
        return metadata
    }

    /**
     * Get all registered reports.
     */
    fun getAll(): List<ReportMetadata> = reports.values.toList()

    /**
     * Get reports filtered by category.
     */
    fun getByCategory(category: ReportCategory): List<ReportMetadata> =
        reports.values.filter { it.category == category }

    /**
     * Get reports filtered by project ID.
     */
    fun getByProject(projectId: Long): List<ReportMetadata> =
        reports.values.filter { projectId in it.projectIds }

    /**
     * Get reports grouped by project name for navigation.
     */
    fun getGroupedByProject(): Map<String, List<ReportMetadata>> {
        val result = mutableMapOf<String, MutableList<ReportMetadata>>()

        reports.values.forEach { report ->
            if (report.isCrossTeam) {
                result.getOrPut("Cross-Team") { mutableListOf() }.add(report)
            } else {
                report.projectNames.values.forEach { projectName ->
                    result.getOrPut(projectName) { mutableListOf() }.add(report)
                }
            }
        }

        // Sort reports within each project by generation date (newest first)
        return result.mapValues { (_, reports) ->
            reports.sortedByDescending { it.generatedAt }
        }
    }

    /**
     * Get recent reports (limited count).
     */
    fun getRecent(limit: Int = 10): List<ReportMetadata> =
        reports.values.sortedByDescending { it.generatedAt }.take(limit)

    /**
     * Save registry to JSON file.
     */
    fun saveToFile(file: File) {
        try {
            file.parentFile?.mkdirs()
            val data = ReportRegistryData(
                reports = reports.values.toList(),
                version = 1,
                lastUpdated = Instant.now()
            )
            file.writeText(JsonFactory().encodeToString(data.toSerializable()))
            L.info("Saved report registry to ${file.absolutePath} (${reports.size} reports)")
        } catch (e: Exception) {
            L.error("Failed to save report registry: ${e.message}")
            throw e
        }
    }

    /**
     * Load registry from JSON file.
     */
    fun loadFromFile(file: File) {
        try {
            if (!file.exists()) {
                L.info("Report registry file not found: ${file.absolutePath}")
                return
            }

            val content = file.readText()
            val data = JsonFactory().decodeFromString<SerializableReportRegistryData>(content)

            reports.clear()
            data.reports.forEach { serializable ->
                val metadata = serializable.toMetadata()
                reports[metadata.id] = metadata
            }

            L.info("Loaded report registry from ${file.absolutePath} (${reports.size} reports)")
        } catch (e: Exception) {
            L.error("Failed to load report registry: ${e.message}")
            // Don't throw - continue with empty registry
        }
    }

    /**
     * Clear all registered reports.
     */
    fun clear() {
        reports.clear()
    }

    /**
     * Get count of registered reports.
     */
    val size: Int get() = reports.size
}

// Serializable versions for JSON

@Serializable
data class SerializableReportRegistryData(
    val reports: List<SerializableReportMetadata>,
    val version: Int = 1,
    val lastUpdated: String = Instant.now().toString()
)

@Serializable
data class SerializableReportMetadata(
    val id: String,
    val name: String,
    val actionType: String,
    val outputFileName: String,
    val projectIds: List<Long>,
    val projectNames: Map<Long, String>,
    val dateRangeStart: String? = null,
    val dateRangeEnd: String? = null,
    val generatedAt: String,
    val category: String,
    val excludeUsers: List<String> = emptyList()
)

// Extension functions for conversion

fun ReportRegistryData.toSerializable(): SerializableReportRegistryData = SerializableReportRegistryData(
    reports = reports.map { it.toSerializable() },
    version = version,
    lastUpdated = lastUpdated.toString()
)

fun ReportMetadata.toSerializable(): SerializableReportMetadata = SerializableReportMetadata(
    id = id,
    name = name,
    actionType = actionType,
    outputFileName = outputFileName,
    projectIds = projectIds,
    projectNames = projectNames,
    dateRangeStart = dateRange?.start?.toString(),
    dateRangeEnd = dateRange?.end?.toString(),
    generatedAt = generatedAt.toString(),
    category = category.name,
    excludeUsers = excludeUsers.toList()
)

fun SerializableReportMetadata.toMetadata(): ReportMetadata = ReportMetadata(
    id = id,
    name = name,
    actionType = actionType,
    outputFileName = outputFileName,
    projectIds = projectIds,
    projectNames = projectNames,
    dateRange = if (dateRangeStart != null && dateRangeEnd != null) {
        DateRange(LocalDate.parse(dateRangeStart), LocalDate.parse(dateRangeEnd))
    } else null,
    generatedAt = Instant.parse(generatedAt),
    category = ReportCategory.valueOf(category),
    excludeUsers = excludeUsers.toSet()
)
