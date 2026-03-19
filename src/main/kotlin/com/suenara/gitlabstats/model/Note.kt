package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/notes.html
 */
@Serializable
data class Note(
    val id: Long,
    val body: String,
    @SerialName("attachment") val attachment: String? = null,
    val author: User,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    val system: Boolean = false,
    @SerialName("noteable_id") val noteableId: Long? = null,
    @SerialName("noteable_type") val noteableType: String? = null,
    @SerialName("project_id") val projectId: Long? = null,
    val resolvable: Boolean = false,
    val resolved: Boolean = false,
    @SerialName("resolved_by") val resolvedBy: User? = null,
    val type: String? = null,
)
