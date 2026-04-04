package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

/**
 * Cached approval data for a merge request.
 * Stores which users approved each MR.
 */
@Entity
data class MrApprovalData(
    @Id var id: Long = 0,                    // ObjectBox auto-generated
    val mrId: Long,                          // GitLab MR id
    val projectId: Long,
    val approverId: Long,                    // User who approved
    val cachedAt: Long
)
