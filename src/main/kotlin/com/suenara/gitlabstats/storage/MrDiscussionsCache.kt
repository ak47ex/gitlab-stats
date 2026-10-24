package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * Cached discussion data for a merge request.
 * Stores full discussion list as JSON for quick retrieval.
 * Key = composite key (projectId_mrId) to ensure uniqueness per project
 */
@Entity
data class MrDiscussionsCache(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    @Unique val compositeKey: String,        // Composite key: "${projectId}_$mrId"
    val mrId: Long,                          // GitLab MR iid
    val projectId: Long,
    var mrState: String,                     // "merged", "closed", "opened"
    var discussionsJson: String,             // Serialized List<Discussion> as JSON
    var cachedAt: Long,                      // Timestamp when cached
    var cacheVersion: Long = 0               // Schema version of discussionsJson (see CURRENT_VERSION)
) {
    companion object {
        // v1 = records whose discussionsJson was serialized from a Discussion model
        // without resolved_at; on mismatch the entry is treated as a cache miss and
        // re-fetched from the API (one-time full refetch after upgrading from v1).
        const val CURRENT_VERSION = 2L

        fun createKey(projectId: Long, mrId: Long): String = "${projectId}_$mrId"
    }
}
