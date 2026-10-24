package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/discussions.html
 *
 * Discussions are threads of comments on issues, merge requests, commits, etc.
 * A discussion can be:
 * - A thread (multiple notes, individualNote = false)
 * - A single comment (individualNote = true)
 */
@Serializable
data class Discussion(
    val id: String,
    @SerialName("individual_note") val individualNote: Boolean,
    val notes: List<DiscussionNote>,
)

/**
 * Note within a discussion.
 * Similar to Note but with discussion-specific fields.
 */
@Serializable
data class DiscussionNote(
    val id: Long,
    val body: String,
    val author: User,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    val system: Boolean = false,
    val resolvable: Boolean = false,
    val resolved: Boolean = false,
    @SerialName("resolved_by") val resolvedBy: User? = null,
    @SerialName("resolved_at") val resolvedAt: String? = null,
    val type: String? = null,
)
