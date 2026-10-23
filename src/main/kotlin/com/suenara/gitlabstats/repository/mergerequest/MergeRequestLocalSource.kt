package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.storage.*
import io.objectbox.kotlin.boxFor
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Local source for cached merge request data.
 * Merged MRs are cached permanently (immutable after merge).
 * Opened MRs have a TTL-based cache.
 *
 * Uses two caching strategies:
 * 1. Metadata cache (MergeRequestData) - for quick queries
 * 2. JSON cache (MergeRequestCache) - for full MR data
 *
 * Every query is closed via use{}: an unclosed Query leaks an LMDB reader
 * slot - the GC finalizer closes the native cursor from another thread,
 * LMDB refuses the cross-thread release and the store eventually hits
 * MDB_READERS_FULL (Storage error -30790) under parallel report threads.
 */
class MergeRequestLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val mrBox: io.objectbox.Box<MergeRequestData>,
    private val mrCacheStore: io.objectbox.Box<MergeRequestCache>,
    private val discussionStore: io.objectbox.Box<MrDiscussionData>,
    private val approvalStore: io.objectbox.Box<MrApprovalData>
) {
    private val isoFormatter = DateTimeFormatter.ISO_DATE_TIME
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // TTL for opened MRs: 1 hour
    private val openedMrTtlMs = 60 * 60 * 1000L

    // === JSON Cache methods (for full MR data) ===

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
     * Get cached MR as full model from JSON cache.
     * Returns null if not cached or expired (for opened MRs).
     */
    fun getMrFromCache(projectId: Long, mrId: Long, mrState: String): MergeRequest? {
        // Decode outside the read tx, see getMrFromCacheByIid.
        val mrJson = store.callInReadTx {
            val compositeKey = MergeRequestCache.createKey(projectId, mrId)
            val cached = mrCacheStore.query(MergeRequestCache_.compositeKey.equal(compositeKey))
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
     * Cache multiple MRs as JSON.
     */
    fun putAllMrsToCache(mrs: List<MergeRequest>) {
        mrs.forEach { putMrToCache(it) }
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

    // === Metadata cache methods (for quick queries) ===

    /**
     * Get cached MR data by GitLab MR id.
     * Returns null if not cached or expired (for opened MRs).
     */
    fun getByGitLabId(mrId: Long): MergeRequestData? {
        return store.callInReadTx {
            mrBox.query(MergeRequestData_.id.equal(mrId))
                .build()
                .use { it.findUnique() }
                ?.takeIf { isValid(it) }
        }
    }

    /**
     * Get cached MR by project and iid.
     */
    fun getByProjectAndIid(projectId: Long, iid: Long): MergeRequestData? {
        return store.callInReadTx {
            mrBox.query(
                MergeRequestData_.projectId.equal(projectId).and(MergeRequestData_.iid.equal(iid))
            )
                .build()
                .use { it.findUnique() }
                ?.takeIf { isValid(it) }
        }
    }

    /**
     * Get all cached MRs for a project with given state.
     */
    fun getAllByProjectAndState(projectId: Long, state: MergeRequest.State): List<MergeRequestData> {
        return store.callInReadTx {
            mrBox.query(
                MergeRequestData_.projectId.equal(projectId)
                    .and(MergeRequestData_.state.equal(state.name.lowercase()))
            )
                .build()
                .use { it.find() }
                .filter { isValid(it) }
        }
    }

    /**
     * Check if cached data is still valid.
     * Merged MRs: always valid (immutable)
     * Opened MRs: valid within TTL
     */
    private fun isValid(data: MergeRequestData): Boolean {
        return when (data.state) {
            "merged" -> true  // Merged MRs never change
            "closed" -> true  // Closed MRs don't change either
            "opened" -> {
                val now = System.currentTimeMillis()
                now - data.cachedAt < openedMrTtlMs
            }
            else -> false
        }
    }

    /**
     * Cache MR data from model (metadata only).
     */
    fun put(mr: MergeRequest, locAdded: Long = 0, locDeleted: Long = 0) {
        store.callInTx {
            val now = System.currentTimeMillis()
            val data = MergeRequestData(
                id = mr.id,
                projectId = mr.projectId,
                iid = mr.iid,
                authorId = mr.author.id,
                state = mr.state.name.lowercase(),
                mergedAt = mr.mergedAt?.let { parseTimestamp(it) },
                createdAt = parseTimestamp(mr.createdAt) ?: now,
                updatedAt = parseTimestamp(mr.updatedAt) ?: now,
                title = mr.title,
                changesCount = mr.changesCount ?: 0L,
                cachedAt = now,
                locAdded = locAdded,
                locDeleted = locDeleted
            )
            mrBox.put(data)
        }
    }

    /**
     * Cache multiple MRs at once.
     */
    fun putAll(mrs: List<MergeRequestData>) {
        store.callInTx {
            mrBox.put(mrs)
        }
    }

    /**
     * Get cached discussions for an MR.
     */
    fun getDiscussions(mrId: Long): List<MrDiscussionData> {
        return store.callInReadTx {
            discussionStore.query(MrDiscussionData_.mrId.equal(mrId))
                .build()
                .use { it.find() }
        }
    }

    /**
     * Cache discussion data.
     */
    fun putDiscussions(discussions: List<MrDiscussionData>) {
        store.callInTx {
            discussionStore.put(discussions)
        }
    }

    /**
     * Get cached approvals for an MR.
     */
    fun getApprovals(mrId: Long): List<MrApprovalData> {
        return store.callInReadTx {
            approvalStore.query(MrApprovalData_.mrId.equal(mrId))
                .build()
                .use { it.find() }
        }
    }

    /**
     * Cache approval data.
     */
    fun putApprovals(approvals: List<MrApprovalData>) {
        store.callInTx {
            approvalStore.put(approvals)
        }
    }

    /**
     * Check if MR is cached.
     */
    fun hasCached(mrId: Long): Boolean {
        return getByGitLabId(mrId) != null
    }

    /**
     * Clear all cached data (for testing/maintenance).
     */
    fun clearAll() {
        store.callInTx {
            mrBox.removeAll()
            mrCacheStore.removeAll()
            discussionStore.removeAll()
            approvalStore.removeAll()
        }
    }

    private fun parseTimestamp(isoString: String): Long? {
        return try {
            LocalDateTime.parse(isoString, isoFormatter)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        fun create(): MergeRequestLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return MergeRequestLocalSource(
                store = store,
                mrBox = store.boxFor(),
                mrCacheStore = store.boxFor(),
                discussionStore = store.boxFor(),
                approvalStore = store.boxFor()
            )
        }
    }
}
