package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

@Entity
data class GroupData(
    @Id(assignable = true) var id: Long = 0,
    val name: String = "",
    val description: String? = null,
    val path: String = "",
    val avatarUrl: String? = null,
    val fullName: String = "",
    val fullPath: String = "",
    val webUrl: String = "",
)
