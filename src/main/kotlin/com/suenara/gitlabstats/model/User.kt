package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/users.html
 */
@Serializable
data class User(
    val id: Long,
    val username: String,
    val name: String,
    val state: String,
    @SerialName("avatar_url") val avatarUrl: String,
    @SerialName("web_url") val webUrl: String,
)