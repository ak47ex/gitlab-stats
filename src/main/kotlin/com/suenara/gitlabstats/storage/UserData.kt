package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

@Entity
data class UserData(
    @Id(assignable = true) var id: Long = 0,
    val username: String = "",
    val name: String = "",
    val state: String = "",
    val avatarUrl: String = "",
    val webUrl: String = "",
)