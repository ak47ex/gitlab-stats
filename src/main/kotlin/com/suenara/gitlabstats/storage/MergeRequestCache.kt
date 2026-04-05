package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * Cached merge request data with full JSON serialization.
 * Stores complete MR data for quick retrieval without API calls.
 * Key = mrId (GitLab MR id)
 */
@Entity
data class MergeRequestCache(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    @Unique val mrId: Long,                  // GitLab MR id (unique key)
    val projectId: Long,
    val iid: Long,                           // MR iid within project
    val authorId: Long,
    var mrState: String,                     // "merged", "closed", "opened"
    var mrJson: String,                      // Serialized MergeRequest as JSON
    var cachedAt: Long                       // Timestamp when cached
)
