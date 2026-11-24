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

    // Set by closeIfOpened() before the underlying store is closed. Both the `store`
    // getter and closeIfOpened() synchronize on the storeDelegate monitor, so the flag
    // check and the store close cannot interleave: a getter either hands out an open
    // store or fails, never a store that is being closed underneath. The monitors do
    // the mutual exclusion; volatile is only a secondary visibility aid for any read
    // that might ever happen outside the monitor.
    @Volatile
    private var closed = false

    val store: io.objectbox.BoxStore
        get() = synchronized(storeDelegate) {
            // Fail fast with a clear message instead of returning a closed store:
            // ObjectBox itself only fails later with an obscure native error.
            check(!closed) { "Box.store accessed after closeIfOpened(); the store is closed" }
            storeDelegate.value
        }

    // Closes the store only if it was actually opened; `isInitialized()` does not force
    // the lazy computation, so a closing call never creates the database connection
    // it is meant to release. Holding the storeDelegate monitor also waits out a
    // concurrent lazy initialization and closes that just-opened store. That works
    // only because kotlin's default `lazy` (SynchronizedLazyImpl) uses the delegate
    // object itself as its initializer lock: the monitor taken here and the
    // initializer's lock are one and the same object, so entering the monitor either
    // runs the initializer or finds it already completed - there is no state where
    // initialization is in progress but `isInitialized()` reports false. This is an
    // implementation detail of stdlib, not part of the `Lazy` contract: a different
    // thread-safety mode (e.g. lazy(PUBLICATION)) or any change to the internal lock
    // would break this coordination silently, without a compile error - closeIfOpened()
    // would skip the close while the getter hands out the just-opened store.
    // If the store was opened, the object is dead after this call: any further access
    // to `store` (directly or via the *Store() wrappers) throws immediately.
    // If it was never opened, this call is a no-op and a later access opens a new
    // store - a close alone must not resurrect or create anything.
    fun closeIfOpened() {
        synchronized(storeDelegate) {
            if (storeDelegate.isInitialized()) {
                closed = true
                storeDelegate.value.close()
            }
        }
    }

    fun userStore(): io.objectbox.Box<UserData> = store.boxFor()

    fun projectStore(): io.objectbox.Box<ProjectData> = store.boxFor()

    fun groupStore(): io.objectbox.Box<GroupData> = store.boxFor()
}