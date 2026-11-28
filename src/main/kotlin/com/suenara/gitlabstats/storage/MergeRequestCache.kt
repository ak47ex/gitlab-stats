package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Index
import io.objectbox.annotation.Unique

/**
 * Cached merge request data with full JSON serialization.
 * Stores complete MR data for quick retrieval without API calls.
 * Key = composite key (projectId_mrId) to ensure uniqueness per project
 */
@Entity
data class MergeRequestCache(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    @Unique val compositeKey: String,        // Composite key: "${projectId}_$mrId"
    val mrId: Long,                          // GitLab MR id
    @Index val projectId: Long,
    @Index val iid: Long,                    // MR iid within project
    val authorId: Long,
    var mrState: String,                     // "merged", "closed", "opened"
    var mrJson: String,                      // Serialized MergeRequest as JSON
    var cachedAt: Long                       // Timestamp when cached
) {
    companion object {
        fun createKey(projectId: Long, mrId: Long): String = "${projectId}_$mrId"
    }
}
