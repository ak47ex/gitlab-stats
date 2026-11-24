package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.storage.UserData
import com.suenara.gitlabstats.storage.UserData_
import io.objectbox.Box

/**
 * Local source for cached user data.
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
class UserLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val userStorage: Box<UserData>,
    private val mapper: UserDataMapper
) : UserDataSource {

    companion object {
        fun create(): UserLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return UserLocalSource(
                store = store,
                userStorage = com.suenara.gitlabstats.storage.Box.userStore(),
                mapper = UserDataMapper()
            )
        }
    }

    override suspend fun getAll(): List<User> {
        return store.callInReadTx { userStorage.all }.map(mapper::userFromData)
    }

    override suspend fun getById(id: Long): User? {
        return store.callInReadTx { userStorage.get(id) }?.let(mapper::userFromData)
    }

    override suspend fun put(item: User) {
        val data = mapper.dataFromUser(item)
        store.callInTx { userStorage.put(data) }
    }

    override suspend fun find(query: String): List<User> {
        return store.callInReadTx {
            userStorage.query(UserData_.username.contains(query).or(UserData_.name.contains(query)))
                .build()
                .use { it.find() }
        }.map(mapper::userFromData)
    }

    override suspend fun getProjectMembers(projectId: Long): List<User> = emptyList()

    override suspend fun getGroupMembers(groupId: Long): List<User> = emptyList()
}
