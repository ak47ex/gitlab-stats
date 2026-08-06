package com.suenara.gitlabstats.storage

import io.objectbox.kotlin.boxFor

object Box {
    // ObjectBox defaults to a 1 GiB ceiling, which the MR cache reaches after roughly two
    // years of runs: it hit exactly 1073725440 bytes on 04.08.2026 and every further write
    // failed with "Database is full, please ensure sufficient disk space" - misleading,
    // since the disk had 39 GB free. Merged MRs are immutable and never evicted, so the
    // cache only grows. Raising the ceiling keeps full-period reports served from cache
    // instead of refetching years of history from the API on every run.
    private const val MAX_DB_SIZE_KB = 8L * 1024 * 1024 // 8 GiB

    val store: io.objectbox.BoxStore = MyObjectBox.builder()
        .name("gitlab-db")
        .maxSizeInKByte(MAX_DB_SIZE_KB)
        .build()

    fun userStore(): io.objectbox.Box<UserData> = store.boxFor()

    fun projectStore(): io.objectbox.Box<ProjectData> = store.boxFor()

    fun groupStore(): io.objectbox.Box<GroupData> = store.boxFor()

    fun developerXPStore(): io.objectbox.Box<DeveloperXPData> = store.boxFor()

    fun userQuestStore(): io.objectbox.Box<UserQuestData> = store.boxFor()

    fun mergeRequestStore(): io.objectbox.Box<MergeRequestData> = store.boxFor()

    fun mrDiscussionStore(): io.objectbox.Box<MrDiscussionData> = store.boxFor()

    fun mrApprovalStore(): io.objectbox.Box<MrApprovalData> = store.boxFor()

    // New cache stores
    fun mergeRequestCacheStore(): io.objectbox.Box<MergeRequestCache> = store.boxFor()

    fun mrDiscussionsCacheStore(): io.objectbox.Box<MrDiscussionsCache> = store.boxFor()

    fun mrApprovalCacheStore(): io.objectbox.Box<MrApprovalCache> = store.boxFor()
}