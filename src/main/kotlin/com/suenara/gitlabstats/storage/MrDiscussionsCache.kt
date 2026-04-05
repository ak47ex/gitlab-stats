package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Unique

/**
 * Cached discussion data for a merge request.
 * Stores full discussion list as JSON for quick retrieval.
 * Key = mrId (GitLab MR id)
 */
@Entity
data class MrDiscussionsCache(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    @Unique val mrId: Long,                  // GitLab MR id (unique key)
    val projectId: Long,
    var mrState: String,                     // "merged", "closed", "opened"
    var discussionsJson: String,             // Serialized List<Discussion> as JSON
    var cachedAt: Long                       // Timestamp when cached
)
