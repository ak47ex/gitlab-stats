package com.suenara.gitlabstats.repository.project

import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.storage.ProjectData
import com.suenara.gitlabstats.storage.ProjectData_
import io.objectbox.Box
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder

/**
 * Local source for cached project data.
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
class ProjectLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val projectStorage: Box<ProjectData>,
    private val mapper: ProjectDataMapper
) : ExtendedDataSource<Project> {

    companion object {
        fun create(): ProjectLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return ProjectLocalSource(
                store = store,
                projectStorage = com.suenara.gitlabstats.storage.Box.projectStore(),
                mapper = ProjectDataMapper()
            )
        }
    }

    override suspend fun getAll(): List<Project> {
        return store.callInReadTx { projectStorage.all }.map(mapper::projectFromData)
    }

    override suspend fun getById(id: Long): Project? {
        return store.callInReadTx { projectStorage.get(id) }?.let(mapper::projectFromData)
    }

    override suspend fun put(item: Project) {
        val data = mapper.dataFromProject(item)
        store.callInTx { projectStorage.put(data) }
    }

    override suspend fun find(query: String): List<Project> {
        return store.callInReadTx {
            projectStorage.query {
                contains(ProjectData_.name, query, QueryBuilder.StringOrder.CASE_INSENSITIVE)
            }.use { it.find() }
        }.map(mapper::projectFromData)
    }
}
