package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.repository.LocalCacheSource
import com.suenara.gitlabstats.storage.GroupData
import io.objectbox.Box

/**
 * Local source for cached group data.
 *
 * Every Box access goes through callInReadTx/callInTx: a bare Box.get/getAll
 * outside a transaction makes ObjectBox attach a thread-local reader to the
 * calling thread, and coroutines on Dispatchers.IO churn through hundreds of
 * threads, each leaking its reader slot until GC - the finalizer releases the
 * native handle from a foreign thread, LMDB refuses it and the store
 * eventually hits MDB_READERS_FULL (Storage error -30790).
 *
 * Mapping runs outside the transaction so the reader slot is held only for
 * the actual read.
 */
class GroupLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val groupStorage: Box<GroupData>,
    private val mapper: GroupDataMapper
) : LocalCacheSource<Group> {

    companion object {
        fun create(): GroupLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return GroupLocalSource(
                store = store,
                groupStorage = com.suenara.gitlabstats.storage.Box.groupStore(),
                mapper = GroupDataMapper()
            )
        }
    }

    override suspend fun getById(id: Long): Group? {
        return store.callInReadTx { groupStorage.get(id) }?.let(mapper::groupFromData)
    }

    override suspend fun put(item: Group) {
        val data = mapper.dataFromGroup(item)
        store.callInTx { groupStorage.put(data) }
    }

    override suspend fun putAll(items: List<Group>) {
        if (items.isEmpty()) return
        val data = items.map(mapper::dataFromGroup)
        store.callInTx { groupStorage.put(data) }
    }
}
