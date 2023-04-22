package com.suenara.gitlabstats.storage

import io.objectbox.Box
import io.objectbox.BoxStore
import io.objectbox.kotlin.boxFor

object Box {
    private val store: BoxStore = MyObjectBox.builder().name("gitlab-db").build()

    fun userStore(): Box<UserData> = store.boxFor<UserData>()

    fun projectStore(): Box<ProjectData> = store.boxFor<ProjectData>()
}