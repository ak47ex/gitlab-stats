package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TaskCompletionStatus(
    val count: Long,
    @SerialName("completed_count") val completedCount: Long,
)