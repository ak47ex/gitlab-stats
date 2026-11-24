package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.L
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
        // JSON is encoded outside the write tx: encoding holds the global
        // ObjectBox write-lock for the whole serialization (the read path
        // already keeps decode out of its tx for the same reason).
        val mrJson = try {
            json.encodeToString(mr)
        } catch (e: Exception) {
            L.warn("MR cache: skipping mr=${mr.id} project=${mr.projectId}, serialization failed: ${e.message}")
            return
        }

        store.callInTx {
            val now = System.currentTimeMillis()
            val compositeKey = MergeRequestCache.createKey(mr.projectId, mr.id)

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
     * Batch caching of full MR data as JSON: a read tx first collects the
     * keys already cached, so JSON encoding is paid only for cache misses
     * (merged MRs are immutable and cached forever - on a warm cache almost
     * the whole list would be encoded in vain otherwise), and a single write
     * tx persists all new entries. Thread-safe: uses ObjectBox callInTx,
     * with a cheap re-check of the keys inside the tx to keep the
     * put-if-absent semantics atomic.
     * MRs that fail serialization are skipped.
     * MRs already cached are left untouched, so MRs that were cached with
     * changes data are not overwritten.
     */
    fun putMrsToCacheIfAbsent(mrs: List<MergeRequest>) {
        if (mrs.isEmpty()) return

        // (MR, composite key) pairs, first MR wins on duplicate keys
        val distinct = mrs
            .map { it to MergeRequestCache.createKey(it.projectId, it.id) }
            .distinctBy { (_, key) -> key }
        val keys = distinct.map { (_, key) -> key }.toTypedArray()

        val existing = store.callInReadTx { existingKeys(keys) }

        // JSON is encoded outside the tx, see putMrToCache. Only cache misses
        // are encoded. Elements are (MR, composite key, MR JSON).
        val encoded = distinct.mapNotNull { (mr, key) ->
            if (key in existing) return@mapNotNull null

            try {
                Triple(mr, key, json.encodeToString(mr))
            } catch (e: Exception) {
                L.warn("MR cache: skipping mr=${mr.id} project=${mr.projectId}, serialization failed: ${e.message}")
                null
            }
        }

        if (encoded.isEmpty()) return

        val now = System.currentTimeMillis()

        store.callInTx {
            // Re-check the keys inside the write tx: entries may have been
            // cached by another thread between the read tx above and here.
            // Existing entries are left untouched.
            val txKeys = encoded.map { (_, key, _) -> key }.toTypedArray()

            val rechecked = existingKeys(txKeys)

            val newEntries = encoded.mapNotNull { (mr, compositeKey, mrJson) ->
                if (compositeKey in rechecked) return@mapNotNull null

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

            if (newEntries.isNotEmpty()) {
                mrCacheStore.put(newEntries)
            }
        }
    }

    /**
     * Keys of cache entries already stored for the given keys.
     * Fetches only the compositeKey property: a full find() would
     * materialize whole entities including the mrJson blobs.
     */
    private fun existingKeys(keys: Array<String>): HashSet<String> =
        mrCacheStore.query(MergeRequestCache_.compositeKey.oneOf(keys))
            .build()
            .use { q -> q.property(MergeRequestCache_.compositeKey).findStrings().toHashSet() }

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
