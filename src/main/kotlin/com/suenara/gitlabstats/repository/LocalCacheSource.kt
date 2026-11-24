package com.suenara.gitlabstats.repository

/**
 * Local cache side of a repository: entities are fetched from the remote
 * source and stored locally, then read back by id.
 */
interface LocalCacheSource<T> : CacheSource<T> {
    suspend fun putAll(items: List<T>)
}
