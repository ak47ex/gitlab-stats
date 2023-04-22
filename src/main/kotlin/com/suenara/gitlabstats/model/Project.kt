package com.suenara.gitlabstats.model

import kotlinx.serialization.Serializable

@Serializable
data class Project(
    val id: Long,
    val name: String,
    val description: String?,
    val path: String,
)