package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * Cached approval data for a merge request.
 * Stores full approval status as JSON for quick retrieval.
 * Key = mrId (GitLab MR id)
 */
@Entity
data class MrApprovalCache(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    @Unique val mrId: Long,                  // GitLab MR id (unique key)
    val projectId: Long,
    var mrState: String,                     // "merged", "closed", "opened"
    var approvalJson: String,                // Serialized ApprovalStatus as JSON
    var cachedAt: Long                       // Timestamp when cached
)
