package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

/**
 * Cached merge request data for ObjectBox storage.
 * Merged MRs are immutable and can be cached permanently.
 */
@Entity
data class MergeRequestData(
    @Id(assignable = true) var id: Long = 0,  // GitLab MR id
    val projectId: Long,
    val iid: Long,
    val authorId: Long,
    val state: String,           // "merged", "opened", "closed"
    val mergedAt: Long?,         // timestamp (milliseconds since epoch)
    val createdAt: Long,
    val updatedAt: Long,
    val title: String,
    val changesCount: Long,
    val cachedAt: Long,          // when this record was cached
    // Pre-calculated LOC for caching
    val locAdded: Long,
    val locDeleted: Long
)
