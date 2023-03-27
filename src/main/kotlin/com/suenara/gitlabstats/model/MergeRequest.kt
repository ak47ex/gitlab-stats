package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * https://docs.gitlab.com/ee/api/merge_requests.html
 */
@Serializable
data class MergeRequest(
    val id: Long,
    val iid: Long,
    @SerialName("project_id")val projectId: Long,
    val title: String,
    val description: String?,
    val state: String,
    @SerialName("created_at")val createdAt: String,
    @SerialName("updated_at")val updatedAt: String,
    @SerialName("merged_by") val mergedBy: User,
    @SerialName("merge_user") val mergeUser: User,
    @SerialName("merged_at") val mergedAt: String,
    @SerialName("closed_by") val closedBy: User?,
    @SerialName("closed_at") val closedAt: String?,
    @SerialName("target_branch") val targetBranch: String,
    @SerialName("source_branch") val sourceBranch: String,
    @SerialName("user_notes_count") val userNotesCount: Long,
    val upvotes: Long,
    val downvotes: Long,
    val author: User,
    val assignees: List<User>,
    val assignee: User?,
    val reviewers: List<User>,
    @SerialName("source_project_id") val sourceProjectId: Long,
    @SerialName("target_project_id") val targetProjectId: Long,
    val labels: List<String>,
    val draft: Boolean,
    @SerialName("work_in_progress") val workInProgress: Boolean,
    @SerialName("milestone") val milestone: String?,
    @SerialName("merge_when_pipeline_succeeds") val mergeWhenPipelineSucceeds: Boolean,
    @SerialName("merge_status") val mergeStatus: String,
    val sha: String,
    @SerialName("merge_commit_sha") val mergeCommitSha: String,
    @SerialName("squash_commit_sha") val squashCommitSha: String?,
    @SerialName("discussion_locked") val discussionLocked: String?,
    @SerialName("should_remove_source_branch") val shouldRemoveSourceBranch: Boolean?,
    @SerialName("force_remove_source_branch") val forceRemoveSourceBranch: Boolean?,
    val reference: String,
    val references: Reference,
    @SerialName("web_url") val webUrl: String,
    @SerialName("time_stats") val timeStats: TimeStats,
    val squash: Boolean,
    @SerialName("task_completion_status") val taskCompletionStatus: TaskCompletionStatus,
    @SerialName("has_conflicts") val hasConflicts: Boolean,
    @SerialName("blocking_discussions_resolved") val blockingDiscussionsResolved: Boolean,
    @SerialName("approvals_before_merge") val approvalsBeforeMerge: Long?,
)