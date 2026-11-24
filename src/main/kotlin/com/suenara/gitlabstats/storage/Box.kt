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

    // LMDB pins a reader slot to a thread, and the default pool of 126 slots is not
    // enough for report generation: the coroutines run on Dispatchers.IO, which churns
    // through hundreds of threads over a long run, and parallel fetches hold read
    // transactions at the same time. CI hit MDB_READERS_FULL (Storage error -30790)
    // mid-run. ObjectBox docs recommend raising max readers for many-threaded apps.
    private const val MAX_READERS = 512

    // The store is built lazily on first access rather than at object initialization:
    // Kotlin initializes an object fully on access to any of its members, so an eager `val`
    // here would open the database even in runs that never touch it (e.g. a finally block
    // that just closes the store). The `lazy` delegate is synchronized by default, which
    // matters because the first access is concurrent by design: ActionController fans
    // actions out in parallel and each one builds repositories that reach this getter
    // within the first milliseconds. A hand-rolled check-then-act here would race and
    // open several BoxStore instances on the same database, leaking all but one.
    private val storeDelegate = lazy {
        MyObjectBox.builder()
            .name("gitlab-db")
            .maxSizeInKByte(MAX_DB_SIZE_KB)
            .maxReaders(MAX_READERS)
            .build()
    }

    val store: io.objectbox.BoxStore
        get() = storeDelegate.value

    // Closes the store only if it was actually opened; `isInitialized()` does not force
    // the lazy computation, so a closing call never creates the database connection
    // it is meant to release.
    fun closeIfOpened() {
        if (storeDelegate.isInitialized()) storeDelegate.value.close()
    }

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