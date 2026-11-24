package com.suenara.gitlabstats.repository

interface DataSource<T> {
    suspend fun getAll(): List<T>
    suspend fun getById(id: Long): T?
    suspend fun put(item: T)
}

/**
 * Local cache side of a repository: entities are fetched from the remote
 * source and stored locally, then read back by id.
 */
interface LocalCacheSource<T> {
    suspend fun getById(id: Long): T?
    suspend fun put(item: T)
}