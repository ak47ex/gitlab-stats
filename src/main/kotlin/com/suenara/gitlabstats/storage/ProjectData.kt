package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

@Entity
data class ProjectData(
    @Id(assignable = true) var id: Long,
    val name: String,
    val description: String?,
    val path: String,
)