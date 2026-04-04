package com.suenara.gitlabstats.storage

import io.objectbox.Box
import io.objectbox.BoxStore
import io.objectbox.kotlin.boxFor

object Box {
    val store: BoxStore = MyObjectBox.builder().name("gitlab-db").build()

    fun userStore(): Box<UserData> = store.boxFor()

    fun projectStore(): Box<ProjectData> = store.boxFor()

    fun groupStore(): Box<GroupData> = store.boxFor()

    fun developerXPStore(): Box<DeveloperXPData> = store.boxFor()

    fun userQuestStore(): Box<UserQuestData> = store.boxFor()

    fun mergeRequestStore(): Box<MergeRequestData> = store.boxFor()

    fun mrDiscussionStore(): Box<MrDiscussionData> = store.boxFor()

    fun mrApprovalStore(): Box<MrApprovalData> = store.boxFor()
}