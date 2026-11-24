package com.suenara.gitlabstats.repository

/**
 * Local cache side of a repository: entities are fetched from the remote
 * source and stored locally, then read back by id.
 */
interface LocalCacheSource<T> : CacheSource<T> {
    /**
     * Persists [items] in a single atomic write transaction.
     * Upsert semantics: entries already stored under the same id are overwritten
     * with the fresh remote data. If-absent caching (keep existing entries) is a
     * different contract - see MergeRequestLocalSource.putMrsToCacheIfAbsent.
     */
    suspend fun putAll(items: List<T>)
}
