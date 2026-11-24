package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.storage.*
import io.objectbox.kotlin.boxFor
import kotlinx.serialization.json.Json

/**
 * Local source for cached merge request data.
 * Merged MRs are cached permanently (immutable after merge).
 * Opened MRs have a TTL-based cache.
 *
 * Full MR data is cached as JSON (MergeRequestCache).
 *
 * Every query is closed via use{}: an unclosed Query leaks an LMDB reader
 * slot - the GC finalizer closes the native cursor from another thread,
 * LMDB refuses the cross-thread release and the store eventually hits
 * MDB_READERS_FULL (Storage error -30790) under parallel report threads.
 */
class MergeRequestLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val mrCacheStore: io.objectbox.Box<MergeRequestCache>
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // TTL for opened MRs: 1 hour
    private val openedMrTtlMs = 60 * 60 * 1000L

    /**
     * Get cached MR by project ID and IID.
     * Returns null if not cached or expired (for opened MRs).
     */
    fun getMrFromCacheByIid(projectId: Long, iid: Long, mrState: String): MergeRequest? {
        // JSON is decoded outside the read tx: parsing holds the reader slot for the
        // whole deserialization, which exhausts the LMDB reader pool under parallel
        // report threads.
        val mrJson = store.callInReadTx {
            val cached = mrCacheStore.query(
                MergeRequestCache_.projectId.equal(projectId)
                    .and(MergeRequestCache_.iid.equal(iid))
            )
                .build()
                .use { it.findUnique() } ?: return@callInReadTx null

            if (!isValidCache(cached, mrState)) return@callInReadTx null

            cached.mrJson
        } ?: return null

        return try {
            json.decodeFromString<MergeRequest>(mrJson)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Get all cached MRs for a project with given state.
     * Returns full MergeRequest models from JSON cache.
     */
    fun getAllMrsFromCache(projectId: Long, state: MergeRequest.State): List<MergeRequest>? {
        // Decode outside the read tx, see getMrFromCacheByIid.
        val jsonList = store.callInReadTx {
            val cached = mrCacheStore.query(
                MergeRequestCache_.projectId.equal(projectId)
                    .and(MergeRequestCache_.mrState.equal(state.name.lowercase()))
            )
                .build()
                .use { it.find() }
                .filter { isValidCache(it, state.name.lowercase()) }

            if (cached.isEmpty()) return@callInReadTx null

            cached.map { it.mrJson }
        } ?: return null

        return jsonList.mapNotNull { mrJson ->
            try {
                json.decodeFromString<MergeRequest>(mrJson)
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * Cache full MR data as JSON.
     */
    fun putMrToCache(mr: MergeRequest) {
        store.callInTx {
            val now = System.currentTimeMillis()
            val compositeKey = MergeRequestCache.createKey(mr.projectId, mr.id)

            val mrJson = try {
                json.encodeToString(mr)
            } catch (e: Exception) {
                return@callInTx // Can't serialize, skip caching
            }

            val existing = mrCacheStore.query(MergeRequestCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            val cacheEntry = if (existing != null) {
                // Preserve the existing ObjectBox ID to avoid unique constraint violation
                existing.apply {
                    this.mrState = mr.state.name.lowercase()
                    this.mrJson = mrJson
                    this.cachedAt = now
                }
            } else {
                MergeRequestCache(
                    compositeKey = compositeKey,
                    mrId = mr.id,
                    projectId = mr.projectId,
                    iid = mr.iid,
                    authorId = mr.author.id,
                    mrState = mr.state.name.lowercase(),
                    mrJson = mrJson,
                    cachedAt = now
                )
            }

            mrCacheStore.put(cacheEntry)
        }
    }

    /**
     * Cache full MR data as JSON only if not already cached.
     * Used by getAll() to avoid overwriting MRs that were cached with changes data.
     * Thread-safe: uses ObjectBox callInTx for atomicity.
     */
    fun putMrToCacheIfAbsent(mr: MergeRequest) {
        store.callInTx {
            val compositeKey = MergeRequestCache.createKey(mr.projectId, mr.id)
            val existing = mrCacheStore.query(MergeRequestCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            if (existing == null) {
                // Not cached, add it
                val now = System.currentTimeMillis()
                val mrJson = try {
                    json.encodeToString(mr)
                } catch (e: Exception) {
                    return@callInTx // Can't serialize, skip caching
                }

                val cacheEntry = MergeRequestCache(
                    compositeKey = compositeKey,
                    mrId = mr.id,
                    projectId = mr.projectId,
                    iid = mr.iid,
                    authorId = mr.author.id,
                    mrState = mr.state.name.lowercase(),
                    mrJson = mrJson,
                    cachedAt = now
                )

                mrCacheStore.put(cacheEntry)
            }
        }
    }

    /**
     * Check if JSON cache is valid.
     */
    private fun isValidCache(cached: MergeRequestCache, mrState: String): Boolean {
        return when (mrState.lowercase()) {
            "merged" -> true
            "closed" -> true
            "opened" -> {
                val now = System.currentTimeMillis()
                now - cached.cachedAt < openedMrTtlMs
            }
            else -> false
        }
    }

    companion object {
        fun create(): MergeRequestLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return MergeRequestLocalSource(
                store = store,
                mrCacheStore = store.boxFor()
            )
        }
    }
}
