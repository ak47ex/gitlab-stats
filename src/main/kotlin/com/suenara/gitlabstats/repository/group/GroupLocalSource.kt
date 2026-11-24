package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.storage.GroupData
import com.suenara.gitlabstats.storage.GroupData_
import io.objectbox.Box
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder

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
 * Every Query is closed via use{} for the same reason: an unclosed Query
 * leaks a reader slot the same way. Mapping runs outside the transaction so
 * the reader slot is held only for the actual read.
 */
class GroupLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val groupStorage: Box<GroupData>,
    private val mapper: GroupDataMapper
) : ExtendedDataSource<Group> {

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

    override suspend fun getAll(): List<Group> {
        return store.callInReadTx { groupStorage.all }.map(mapper::groupFromData)
    }

    override suspend fun getById(id: Long): Group? {
        return store.callInReadTx { groupStorage.get(id) }?.let(mapper::groupFromData)
    }

    override suspend fun put(item: Group) {
        val data = mapper.dataFromGroup(item)
        store.callInTx { groupStorage.put(data) }
    }

    override suspend fun find(query: String): List<Group> {
        return store.callInReadTx {
            groupStorage.query {
                contains(GroupData_.name, query, QueryBuilder.StringOrder.CASE_INSENSITIVE)
            }.use { it.find() }
        }.map(mapper::groupFromData)
    }
}
