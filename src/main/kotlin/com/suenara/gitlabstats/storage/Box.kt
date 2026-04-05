package com.suenara.gitlabstats.storage

import io.objectbox.kotlin.boxFor

object Box {
    val store: io.objectbox.BoxStore = MyObjectBox.builder().name("gitlab-db").build()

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