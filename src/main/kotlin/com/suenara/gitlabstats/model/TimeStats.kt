package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TimeStats(
    @SerialName("time_estimate") val timeEstimate: Long,
    @SerialName("total_time_spent") val totalTimeSpent: Long,
    @SerialName("human_time_estimate") val humanTimeEstimate: String?,
    @SerialName("human_total_time_spent") val humanTotalTimeSpent: String?
)