package com.suenara.gitlabstats.repository.discussion

import com.suenara.gitlabstats.model.Discussion
import com.suenara.gitlabstats.storage.MrDiscussionsCache
import com.suenara.gitlabstats.storage.MrDiscussionsCache_
import io.objectbox.kotlin.boxFor
import kotlinx.serialization.json.Json

/**
 * Local source for cached discussion data.
 * Stores full discussion data serialized as JSON.
 * Discussions for merged/closed MRs are cached permanently (immutable).
 * Discussions for opened MRs have a TTL-based cache.
 */
class DiscussionLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val cacheStore: io.objectbox.Box<MrDiscussionsCache>
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // TTL for opened MR discussions: 1 hour
    private val openedMrTtlMs = 60 * 60 * 1000L

    /**
     * Get cached discussions for an MR.
     * Returns null if not cached or expired.
     * mrState should be "merged", "closed", or "opened"
     */
    fun getMrDiscussions(projectId: Long, mrId: Long, mrState: String): List<Discussion>? {
        // JSON is decoded outside the read tx: parsing holds the reader slot for the
        // whole deserialization, which exhausts the LMDB reader pool under parallel
        // report threads.
        val discussionsJson = store.callInReadTx {
            val compositeKey = MrDiscussionsCache.createKey(projectId, mrId)
            val cachedData = cacheStore.query(MrDiscussionsCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            if (cachedData == null) return@callInReadTx null

            // Version check must happen BEFORE isValid: merged/closed entries are
            // always "valid" by TTL rules, so only the version can invalidate them.
            // Old v1 records lack resolved_at in discussionsJson and must be re-fetched.
            if (cachedData.cacheVersion != MrDiscussionsCache.CURRENT_VERSION) return@callInReadTx null

            // Check if cache is valid based on MR state
            if (!isValid(cachedData, mrState)) return@callInReadTx null

            cachedData.discussionsJson
        } ?: return null

        // Deserialize discussions from JSON
        return try {
            json.decodeFromString<List<Discussion>>(discussionsJson)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Cache discussions for an MR.
     */
    fun putMrDiscussions(mrId: Long, projectId: Long, discussions: List<Discussion>, mrState: String) {
        store.callInTx {
            val now = System.currentTimeMillis()
            val compositeKey = MrDiscussionsCache.createKey(projectId, mrId)

            // Serialize discussions to JSON
            val discussionsJson = try {
                json.encodeToString(discussions)
            } catch (e: Exception) {
                return@callInTx // Can't serialize, skip caching
            }

            // Find existing cache entry or create new one
            val existing = cacheStore.query(MrDiscussionsCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            val cacheEntry = if (existing != null) {
                // Preserve the existing ObjectBox ID to avoid unique constraint violation
                existing.apply {
                    this.mrState = mrState
                    this.discussionsJson = discussionsJson
                    this.cachedAt = now
                    this.cacheVersion = MrDiscussionsCache.CURRENT_VERSION
                }
            } else {
                MrDiscussionsCache(
                    compositeKey = compositeKey,
                    mrId = mrId,
                    projectId = projectId,
                    mrState = mrState,
                    discussionsJson = discussionsJson,
                    cachedAt = now,
                    cacheVersion = MrDiscussionsCache.CURRENT_VERSION
                )
            }

            cacheStore.put(cacheEntry)
        }
    }

    /**
     * Check if discussions are cached for an MR.
     */
    fun hasDiscussions(projectId: Long, mrId: Long): Boolean {
        return store.callInReadTx {
            val compositeKey = MrDiscussionsCache.createKey(projectId, mrId)
            cacheStore.query(MrDiscussionsCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.count() } > 0
        }
    }

    /**
     * Check if cached data is still valid.
     * Merged/closed MRs: always valid (immutable)
     * Opened MRs: valid within TTL
     */
    private fun isValid(cachedData: MrDiscussionsCache, mrState: String): Boolean {
        return when (mrState.lowercase()) {
            "merged" -> true  // Merged MRs never change
            "closed" -> true  // Closed MRs don't change either
            "opened" -> {
                val now = System.currentTimeMillis()
                now - cachedData.cachedAt < openedMrTtlMs
            }
            else -> false
        }
    }

    /**
     * Clear all cached discussions.
     */
    fun clearAll() {
        store.callInTx {
            cacheStore.removeAll()
        }
    }

    companion object {
        fun create(): DiscussionLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return DiscussionLocalSource(store, store.boxFor())
        }
    }
}
