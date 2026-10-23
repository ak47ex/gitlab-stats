package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.storage.MrApprovalCache
import com.suenara.gitlabstats.storage.MrApprovalCache_
import io.objectbox.kotlin.boxFor
import kotlinx.serialization.json.Json

/**
 * Local source for cached approval data.
 * Stores full approval status serialized as JSON.
 * Approvals for merged/closed MRs are cached permanently (immutable).
 * Approvals for opened MRs have a TTL-based cache.
 */
class ApprovalLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val cacheStore: io.objectbox.Box<MrApprovalCache>
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // TTL for opened MR approvals: 1 hour
    private val openedMrTtlMs = 60 * 60 * 1000L

    /**
     * Get cached approval status for an MR.
     * Returns null if not cached or expired.
     * mrState should be "merged", "closed", or "opened"
     */
    fun getApprovalStatus(projectId: Long, mrId: Long, mrState: String): ApprovalStatus? {
        // JSON is decoded outside the read tx: parsing holds the reader slot for the
        // whole deserialization, which exhausts the LMDB reader pool under parallel
        // report threads.
        val approvalJson = store.callInReadTx {
            val compositeKey = MrApprovalCache.createKey(projectId, mrId)
            val cachedData = cacheStore.query(MrApprovalCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            if (cachedData == null) return@callInReadTx null

            // Check if cache is valid based on MR state
            if (!isValid(cachedData, mrState)) return@callInReadTx null

            cachedData.approvalJson
        } ?: return null

        // Deserialize from JSON
        return try {
            json.decodeFromString<ApprovalStatus>(approvalJson)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Cache approval status for an MR.
     */
    fun putApprovalStatus(mrId: Long, projectId: Long, approvalStatus: ApprovalStatus, mrState: String) {
        store.callInTx {
            val now = System.currentTimeMillis()
            val compositeKey = MrApprovalCache.createKey(projectId, mrId)

            // Serialize to JSON
            val approvalJson = try {
                json.encodeToString(approvalStatus)
            } catch (e: Exception) {
                return@callInTx // Can't serialize, skip caching
            }

            // Find existing cache entry or create new one
            val existing = cacheStore.query(MrApprovalCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.findUnique() }

            val cacheEntry = if (existing != null) {
                // Preserve the existing ObjectBox ID to avoid unique constraint violation
                existing.apply {
                    this.mrState = mrState
                    this.approvalJson = approvalJson
                    this.cachedAt = now
                }
            } else {
                MrApprovalCache(
                    compositeKey = compositeKey,
                    mrId = mrId,
                    projectId = projectId,
                    mrState = mrState,
                    approvalJson = approvalJson,
                    cachedAt = now
                )
            }

            cacheStore.put(cacheEntry)
        }
    }

    /**
     * Check if approvals are cached for an MR.
     */
    fun hasApprovals(projectId: Long, mrId: Long): Boolean {
        return store.callInReadTx {
            val compositeKey = MrApprovalCache.createKey(projectId, mrId)
            cacheStore.query(MrApprovalCache_.compositeKey.equal(compositeKey))
                .build()
                .use { it.count() } > 0
        }
    }

    /**
     * Check if cached data is still valid.
     * Merged/closed MRs: always valid (immutable)
     * Opened MRs: valid within TTL
     */
    private fun isValid(cachedData: MrApprovalCache, mrState: String): Boolean {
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
     * Clear all cached approvals.
     */
    fun clearAll() {
        store.callInTx {
            cacheStore.removeAll()
        }
    }

    companion object {
        fun create(): ApprovalLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return ApprovalLocalSource(store, store.boxFor())
        }
    }
}
