package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

/**
 * Cached discussion data for a merge request.
 * Stores thread metadata for quick access without API calls.
 */
@Entity
data class MrDiscussionData(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    val mrId: Long,                          // GitLab MR id
    val projectId: Long,
    val discussionId: String,                // GitLab discussion id
    val threadAuthorId: Long,
    val createdAt: Long,
    val notesCount: Int,
    val cachedAt: Long
)
