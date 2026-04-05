@file:Suppress("unused")

package com.suenara.gitlabstats.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * https://docs.gitlab.com/ee/api/merge_requests.html
 */
@Serializable
data class MergeRequest(
    val id: Long,
    val iid: Long,
    @SerialName("project_id") val projectId: Long,
    val title: String,
    val description: String?,
    val state: State,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("merged_by") val mergedBy: User?,
    @SerialName("merge_user") val mergeUser: User?,
    @SerialName("merged_at") val mergedAt: String?,
    @SerialName("closed_by") val closedBy: User?,
    @SerialName("closed_at") val closedAt: String?,
    @SerialName("target_branch") val targetBranch: String,
    @SerialName("source_branch") val sourceBranch: String,
    @SerialName("user_notes_count") val userNotesCount: Long,
    val upvotes: Long,
    val downvotes: Long,
    val author: User,
    val assignees: List<User>?,
    val assignee: User?,
    val reviewers: List<User>?,
    @SerialName("source_project_id") val sourceProjectId: Long,
    @SerialName("target_project_id") val targetProjectId: Long,
    val labels: List<String>?,
    val draft: Boolean,
    val imported: Boolean? = false,
    @SerialName("imported_from") val importedFrom: String? = null,
    val locked: Boolean? = false,
    @SerialName("work_in_progress") val workInProgress: Boolean,
    @SerialName("milestone") val milestone: Milestone?,
    @SerialName("merge_when_pipeline_succeeds") val mergeWhenPipelineSucceeds: Boolean?,
    @SerialName("merge_status") val mergeStatus: MergeStatus,
    @SerialName("detailed_merge_status") val detailedMergeStatus: String? = null,
    val sha: String?,
    @SerialName("merge_commit_sha") val mergeCommitSha: String?,
    @SerialName("squash_commit_sha") val squashCommitSha: String?,
    @SerialName("discussion_locked") val discussionLocked: String?,
    @SerialName("should_remove_source_branch") val shouldRemoveSourceBranch: Boolean?,
    @SerialName("force_remove_source_branch") val forceRemoveSourceBranch: Boolean?,
    val reference: String?,
    val references: Reference?,
    @SerialName("web_url") val webUrl: String,
    @SerialName("time_stats") val timeStats: TimeStats?,
    val squash: Boolean?,
    @SerialName("task_completion_status") val taskCompletionStatus: TaskCompletionStatus?,
    @SerialName("has_conflicts") val hasConflicts: Boolean?,
    @SerialName("blocking_discussions_resolved") val blockingDiscussionsResolved: Boolean?,
    @SerialName("approvals_before_merge") val approvalsBeforeMerge: Long?,
    @SerialName("changes_count")
    @Serializable(with = ChangesCountSerializer::class)
    val changesCount: Long? = null,
    val changes: List<MrChange>? = null,
) {
    @Serializable
    data class Milestone(
        val id: Long? = null,
        val iid: Long? = null,
        val title: String? = null,
        val description: String? = null,
        val state: String? = null,
        @SerialName("created_at") val createdAt: String? = null,
        @SerialName("updated_at") val updatedAt: String? = null,
        @SerialName("due_date") val dueDate: String? = null,
        @SerialName("start_date") val startDate: String? = null,
        @SerialName("web_url") val webUrl: String? = null
    )
    @Serializable()
    enum class State {
        @SerialName("all")
        ALL,

        @SerialName("opened")
        OPENED,

        @SerialName("closed")
        CLOSED,

        @SerialName("locked")
        LOCKED,

        @SerialName("merged")
        MERGED;
    }

    @Serializable
    enum class MergeStatus {
        @SerialName("cannot_be_merged_recheck")
        CANNOT_BE_MERGED_RECHECK,

        @SerialName("can_be_merged")
        CAN_BE_MERGED,

        @SerialName("unchecked")
        UNCHECKED,

        @SerialName("checking")
        CHECKING,

        @SerialName("cannot_be_merged")
        CANNOT_BE_MERGED
    }

    @Serializable
    enum class DetailedMergeStatus {
        @SerialName("blocked_status")
        BLOCKED_STATUS, //Blocked by another merge request.

        @SerialName("broken_status")
        BROKEN_STATUS, //Can't merge into the target branch due to a potential conflict.

        @SerialName("checking")
        CHECKING, //Git is testing if a valid merge is possible.

        @SerialName("unchecked")
        UNCHECKED, //Git has not yet tested if a valid merge is possible.

        @SerialName("ci_must_pass")
        CI_MUST_PASS, //A CI/CD pipeline must succeed before merge.

        @SerialName("ci_still_running")
        CI_STILL_RUNNING, //A CI/CD pipeline is still running.

        @SerialName("discussions_not_resolved")
        DISCUSSIONS_NOT_RESOLVED, //All discussions must be resolved before merge.

        @SerialName("draft_status")
        DRAFT_STATUS, //Can't merge because the merge request is a draft.

        @SerialName("external_status_checks")
        EXTERNAL_STATUS_CHECKS, //All status checks must pass before merge.

        @SerialName("mergeable")
        MERGEABLE, //The branch can merge cleanly into the target branch.

        @SerialName("not_approved")
        NOT_APPROVED, //Approval is required before merge.

        @SerialName("not_open")
        NOT_OPEN, //The merge request must be open before merge.

        @SerialName("policies_denied")
        POLICIES_DENIED, //The merge request contains denied policies.

        @SerialName("conflict")
        CONFLICT, //Merge request has conflicts.
    }
}

/**
 * Single file change in merge request.
 */
@Serializable
data class MrChange(
    @SerialName("old_path") val oldPath: String,
    @SerialName("new_path") val newPath: String,
    val diff: String? = null,
    @SerialName("new_file") val newFile: Boolean = false,
    @SerialName("renamed_file") val renamedFile: Boolean = false,
    @SerialName("deleted_file") val deletedFile: Boolean = false,
) {
    /**
     * Parse diff and count additions/deletions.
     * Returns Pair(additions, deletions)
     */
    fun countLines(): Pair<Long, Long> {
        if (diff.isNullOrBlank()) return Pair(0L, 0L)

        var additions = 0L
        var deletions = 0L

        diff.lines().forEach { line ->
            when {
                line.startsWith("+") && !line.startsWith("++") -> additions++
                line.startsWith("-") && !line.startsWith("--") -> deletions++
            }
        }

        return Pair(additions, deletions)
    }
}

/**
 * Custom serializer for changes_count field.
 * GitLab API may return values like "709+" when the count exceeds a threshold,
 * indicating "709 or more" changes.
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
object ChangesCountSerializer : KSerializer<Long?> {
    override val descriptor = PrimitiveSerialDescriptor("ChangesCount", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Long? {
        val value = decoder.decodeString()
        if (value.isNullOrEmpty()) return null
        // Remove trailing '+' if present and parse as Long
        return value.removeSuffix("+").toLongOrNull()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value != null) {
            encoder.encodeString(value.toString())
        } else {
            encoder.encodeNull()
        }
    }
}
