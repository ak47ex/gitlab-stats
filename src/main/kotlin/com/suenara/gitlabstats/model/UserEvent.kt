package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/events.html
 */
@Serializable
data class UserEvent(
    val id: Long,
    val title: String? = null,
    @SerialName("project_id") val projectId: Long? = null,
    @SerialName("action_name") val actionName: String,
    @SerialName("target_id") val targetId: Long? = null,
    @SerialName("target_type") val targetType: String? = null,
    @SerialName("author_id") val authorId: Long? = null,
    @SerialName("target_title") val targetTitle: String? = null,
    @SerialName("created_at") val createdAt: String,
    val author: User? = null,
    @SerialName("push_data") val pushData: PushData? = null,
    @SerialName("note") val note: Note? = null,
) {
    @Serializable
    data class PushData(
        @SerialName("commit_count") val commitCount: Int? = null,
        @SerialName("action") val action: String? = null,
        @SerialName("ref_type") val refType: String? = null,
        @SerialName("ref") val ref: String? = null,
        @SerialName("commit_to") val commitTo: String? = null,
        @SerialName("commit_from") val commitFrom: String? = null,
        @SerialName("ref_count") val refCount: Int? = null,
    )
}

enum class EventAction(val value: String) {
    CREATED("created"),
    UPDATED("updated"),
    CLOSED("closed"),
    REOPENED("reopened"),
    PUSHED("pushed"),
    COMMENTED("commented"),
    MERGED("merged"),
    JOINED("joined"),
    LEFT("left"),
    DESTROYED("destroyed"),
    EXPIRED("expired"),
    REMOVED("removed"),
    DELETED("deleted"),
    APPROVED("approved"),
    UNAPPROVED("unapproved"),
}

enum class EventTargetType(val value: String) {
    ISSUE("Issue"),
    MERGE_REQUEST("MergeRequest"),
    NOTE("Note"),
    PROJECT("Project"),
    SNIPPET("Snippet"),
    MILESTONE("Milestone"),
    COMMIT("Commit"),
    WIKI("Wiki"),
    DESIGNS("Designs"),
}
