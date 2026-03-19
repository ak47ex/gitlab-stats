package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/commits.html
 */
@Serializable
data class Commit(
    val id: String,
    @SerialName("short_id") val shortId: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("parent_ids") val parentIds: List<String>? = null,
    val title: String,
    val message: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_email") val authorEmail: String,
    @SerialName("authored_date") val authoredDate: String,
    @SerialName("committer_name") val committerName: String,
    @SerialName("committer_email") val committerEmail: String,
    @SerialName("committed_date") val committedDate: String,
    val trailers: Map<String, String>? = null,
    @SerialName("extended_trailers") val extendedTrailers: Map<String, List<String>>? = null,
    @SerialName("web_url") val webUrl: String,
    val stats: CommitStats? = null,
)

@Serializable
data class CommitStats(
    val additions: Long,
    val deletions: Long,
    val total: Long,
)
