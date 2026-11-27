package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.storage.*
import com.suenara.gitlabstats.util.GitLabTime
import io.objectbox.kotlin.boxFor
import kotlinx.serialization.json.Json
import java.time.ZoneOffset

/**
 * Local source for cached merge request data.
 * Merged and closed MRs are cached permanently (immutable after merge).
 * Opened MRs are not cached: the list refresh path removes legacy opened rows.
 *
 * Full MR data is cached as JSON (MergeRequestCache). A separate [MrListSnapshot]
 * row per project records the moment from which the cache is known to be complete,
 * so the repository can serve a list from the cache plus an `updated_after` delta.
 *
 * Every Box access goes through callInReadTx/callInTx: a bare Box.get/getAll
 * outside a transaction makes ObjectBox attach a thread-local reader to the
 * calling thread, and coroutines on Dispatchers.IO churn through hundreds of
 * threads, each leaking its reader slot until GC. The finalizer releases the
 * native handle from a foreign thread - ObjectBox logs
 * `destroying inactive transaction in non-owner thread`, and once the reader
 * pool is exhausted the store hits MDB_READERS_FULL (Storage error -30790).
 *
 * Every query is closed via use{} for the same reason: an unclosed Query
 * leaks a reader slot, the GC finalizer closes the native cursor from another
 * thread, LMDB refuses the cross-thread release and the store eventually hits
 * MDB_READERS_FULL (Storage error -30790) under parallel report threads.
 */
class MergeRequestLocalSource private constructor(
    private val store: io.objectbox.BoxStore,
    private val mrCacheStore: io.objectbox.Box<MergeRequestCache>,
    private val snapshotStore: io.objectbox.Box<MrListSnapshot>
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Non-opened MRs of a project read from the cache, plus the ids of rows that failed to decode. */
    data class CachedMrList(
        val mergeRequests: List<MergeRequest>,
        val undecodableIds: List<Long>,
    )

    /**
     * Get cached MR by project ID and IID.
     * Returns null if not cached. Only merged/closed MRs are valid cached states.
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
     * Non-opened MRs of a project read from the cache, for the list snapshot path.
     *
     * Read like [getAllMrsFromCache]: entities are fetched inside the read tx and the
     * JSON is decoded outside it. Legacy rows with state "opened" are skipped (opened
     * MRs are not cached any more). Rows whose JSON does not decode are reported through
     * [CachedMrList.undecodableIds] instead of silently dropping - for a list snapshot a
     * dropped row would be a silently lost MR. An empty result is valid (a project with
     * no non-opened MRs can still have a snapshot marker).
     */
    fun getNonOpenedMrsFromCache(projectId: Long): CachedMrList {
        val rows = store.callInReadTx {
            mrCacheStore.query(MergeRequestCache_.projectId.equal(projectId))
                .build()
                .use { it.find() }
        }

        val mergeRequests = ArrayList<MergeRequest>(rows.size)
        val undecodableIds = ArrayList<Long>()
        for (row in rows) {
            if (row.mrState.equals("opened", ignoreCase = true)) continue

            val mr = try {
                json.decodeFromString<MergeRequest>(row.mrJson)
            } catch (e: Exception) {
                undecodableIds.add(row.id)
                continue
            }
            mergeRequests.add(mr)
        }
        return CachedMrList(mergeRequests, undecodableIds)
    }

    /** Remove cache rows by their ObjectBox ids (used to repair rows whose JSON does not decode). */
    fun deleteMrsFromCache(objectBoxIds: List<Long>) {
        if (objectBoxIds.isEmpty()) return
        store.callInTx { mrCacheStore.removeByIds(objectBoxIds) }
    }

    /**
     * Drop the list snapshot marker of a project, so the next run no longer trusts the
     * cache and rebuilds it with a full listing.
     */
    fun deleteListSnapshot(projectId: Long) {
        store.callInTx { snapshotStore.remove(projectId) }
    }

    /**
     * Start instant (epoch millis) of the listing whose cache write last made the
     * non-opened cache complete, or null if there is none.
     */
    fun getListSnapshotTime(projectId: Long): Long? =
        store.callInReadTx { snapshotStore.get(projectId) }?.completeAt

    /**
     * Record the start instant of a listing - a full listing or a warm `updated_after`
     * delta, whichever last rewrote the non-opened cache - after its cache write
     * succeeded. The marker therefore never runs ahead of the cached content.
     *
     * Plain overwrite, not max: a marker far in the future (skewed clock, migrated
     * database) must be resettable to a sane value, otherwise every run would stay cold.
     * Writing an older marker is safe - the next run just fetches a larger delta.
     */
    fun putListSnapshot(projectId: Long, completeAt: Long) {
        store.callInTx {
            snapshotStore.put(MrListSnapshot(projectId = projectId, completeAt = completeAt))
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
     * Upsert the given MRs into the cache: new non-opened MRs are inserted, existing
     * rows are rewritten with the incoming data (preserving cached `changes` /
     * `changesCount`), and cached rows of MRs that are opened now are removed.
     *
     * Whether an existing row may be skipped depends on [skipUnchangedRows]:
     * - A full listing passes true. An existing row whose stored state matches and
     *   whose MR was updated at least [CLOCK_TOLERANCE_MS] earlier than the row was
     *   cached is left as is, so a warm refresh does not rewrite the whole cache.
     *   Skipping is safe only because [needsUpdate] applies exactly that gate, so the
     *   row already holds this MR's content; loosen that comparison and a skipped
     *   change is lost for good.
     * - A delta passes false: the delta is by definition the set of changed MRs, so
     *   every existing row in it is rewritten. Skipping here would let a genuine
     *   update (opened while merged, say) miss the cache forever once the marker
     *   moves past it.
     *
     * JSON is decoded only for rows that are actually updated and encoding happens
     * outside the write transaction.
     *
     * Returns true when everything that had to be written was written. False - an
     * encode failure, or a row changed by a concurrent writer between the read and
     * write transactions - tells the caller to keep its snapshot marker where it is,
     * so the next run fetches the same delta again instead of losing an update.
     */
    fun refreshMrsFromList(mrs: List<MergeRequest>, skipUnchangedRows: Boolean): Boolean {
        if (mrs.isEmpty()) return true

        // First MR wins on a duplicate key, matching putMrsToCacheIfAbsent.
        val distinct = LinkedHashMap<String, MergeRequest>()
        for (mr in mrs) {
            distinct.putIfAbsent(MergeRequestCache.createKey(mr.projectId, mr.id), mr)
        }

        val now = System.currentTimeMillis()
        var allPersisted = true
        for (batch in distinct.entries.chunked(REFRESH_BATCH_SIZE)) {
            if (!refreshBatch(batch, now, skipUnchangedRows)) allPersisted = false
        }
        return allPersisted
    }

    /**
     * Upsert one batch of (composite key -> MR) pairs, see [refreshMrsFromList].
     * Reads the existing rows as columns only (no mrJson blobs), decodes the previous
     * JSON only for rows that are updated and re-checks both inserted keys and the
     * cached timestamps of updated rows inside the write tx.
     */
    private fun refreshBatch(
        batch: List<Map.Entry<String, MergeRequest>>,
        now: Long,
        skipUnchangedRows: Boolean,
    ): Boolean {
        val keys = batch.map { it.key }.toTypedArray()
        val existing = store.callInReadTx { existingRows(keys) }

        val inserts = ArrayList<Pair<MergeRequest, String>>()   // (MR, JSON)
        val updates = ArrayList<RowUpdate>()
        val removals = ArrayList<Long>()                        // ObjectBox ids of opened rows
        var allPersisted = true

        for ((key, mr) in batch) {
            val row = existing[key]

            if (mr.state == MergeRequest.State.OPENED) {
                // Opened MRs are not cached; drop any legacy row that still exists.
                if (row != null) removals.add(row.objectBoxId)
                continue
            }

            if (skipUnchangedRows && row != null && !needsUpdate(mr, row)) continue

            val mrToEncode = if (row != null) withPreservedChanges(mr, row.objectBoxId) else mr
            val mrJson = try {
                json.encodeToString(mrToEncode)
            } catch (e: Exception) {
                L.warn("MR cache: skipping mr=${mr.id} project=${mr.projectId}, serialization failed: ${e.message}")
                allPersisted = false
                continue
            }

            if (row == null) {
                inserts.add(mr to mrJson)
            } else {
                updates.add(RowUpdate(row.objectBoxId, row.cachedAt, mr.state.name.lowercase(), mrJson))
            }
        }

        store.callInTx {
            // Re-check inserted keys inside the write tx: a parallel action on the same
            // project may have inserted the same composite key between the read tx above
            // and here. Leave that row untouched instead of putting it again, which would
            // break the unique key. The other row carries the same delta data, but the
            // snapshot marker is held back so the next run verifies it.
            if (inserts.isNotEmpty()) {
                val insertKeys = inserts.map { (mr, _) ->
                    MergeRequestCache.createKey(mr.projectId, mr.id)
                }.toTypedArray()
                val appeared = existingKeys(insertKeys)
                if (appeared.isNotEmpty()) {
                    L.info("MR cache: ${appeared.size} row(s) appeared concurrently, skipping insert")
                    allPersisted = false
                }
                val newEntries = inserts
                    .filterNot { (mr, _) ->
                        MergeRequestCache.createKey(mr.projectId, mr.id) in appeared
                    }
                    .map { (mr, mrJson) ->
                        MergeRequestCache(
                            compositeKey = MergeRequestCache.createKey(mr.projectId, mr.id),
                            mrId = mr.id,
                            projectId = mr.projectId,
                            iid = mr.iid,
                            authorId = mr.author.id,
                            mrState = mr.state.name.lowercase(),
                            mrJson = mrJson,
                            cachedAt = now
                        )
                    }
                if (newEntries.isNotEmpty()) mrCacheStore.put(newEntries)
            }

            if (removals.isNotEmpty()) {
                mrCacheStore.removeByIds(removals)
            }

            // Re-check each updated row: if cachedAt moved since the read tx, a
            // concurrent writer (another delta or putMrToCache) changed the row - skip
            // it rather than overwrite fresher data or resurrect stale `changes`.
            for (update in updates) {
                val current = mrCacheStore.get(update.objectBoxId)
                if (current == null || current.cachedAt != update.readCachedAt) {
                    allPersisted = false
                    continue
                }
                current.mrState = update.mrState
                current.mrJson = update.mrJson
                current.cachedAt = now
                mrCacheStore.put(current)
            }
        }

        return allPersisted
    }

    /**
     * Whether an existing row of a full listing should be rewritten with the incoming
     * MR: a different state, or the MR updated at/after the row was cached (with the
     * clock tolerance). Only the full-listing gate uses this; a delta rewrites every
     * row. An unparseable timestamp is treated as an update - a missed genuine change
     * is a silent loss, while a needless rewrite just re-stores the same data.
     */
    private fun needsUpdate(mr: MergeRequest, row: ExistingRow): Boolean {
        if (row.mrState != mr.state.name.lowercase()) return true

        val updatedEpoch = GitLabTime.parseDateTime(mr.updatedAt)
            ?.toInstant(ZoneOffset.UTC)
            ?.toEpochMilli() ?: return true

        return updatedEpoch > row.cachedAt - CLOCK_TOLERANCE_MS
    }

    /**
     * Incoming MR with the cached `changes`/`changesCount` carried over from the row
     * being replaced, so an update does not discard the diff cache (getWithChanges would
     * otherwise re-fetch every MR from the API). A missing or undecodable previous row
     * yields the incoming MR as is - the row is being repaired.
     */
    private fun withPreservedChanges(mr: MergeRequest, objectBoxId: Long): MergeRequest {
        val previous = try {
            // In a read tx like every other Box access: a bare Box.get is not closed
            // from the calling thread (mechanism in the class KDoc) and surfaces as
            // "destroying inactive transaction in non-owner thread".
            store.callInReadTx { mrCacheStore.get(objectBoxId) }?.mrJson
        } catch (e: Exception) {
            L.warn("MR cache: previous row read failed mr=${mr.id} project=${mr.projectId}: ${e.message}")
            null
        } ?: return mr

        val previousMr = try {
            json.decodeFromString<MergeRequest>(previous)
        } catch (e: Exception) {
            return mr
        }

        return mr.copy(
            changes = previousMr.changes,
            changesCount = previousMr.changesCount ?: mr.changesCount
        )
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
     * Existing rows for the given composite keys, read as columns only: the mrJson
     * blobs are not materialized. findIds() and the property queries run the same
     * filter in the same default order (by id), so the arrays align by index.
     */
    private fun existingRows(keys: Array<String>): Map<String, ExistingRow> {
        val rows = HashMap<String, ExistingRow>()
        mrCacheStore.query(MergeRequestCache_.compositeKey.oneOf(keys))
            .build()
            .use { q ->
                val ids = q.findIds()
                val compositeKeys = q.property(MergeRequestCache_.compositeKey).findStrings()
                val cachedAts = q.property(MergeRequestCache_.cachedAt).findLongs()
                val states = q.property(MergeRequestCache_.mrState).findStrings()
                for (i in compositeKeys.indices) {
                    rows[compositeKeys[i]] = ExistingRow(ids[i], cachedAts[i], states[i])
                }
            }
        return rows
    }

    /**
     * Check if JSON cache is valid. Only merged/closed MRs are cached for good;
     * opened MRs have no cached copy (legacy opened rows are removed by the refresh).
     */
    private fun isValidCache(cached: MergeRequestCache, mrState: String): Boolean {
        return when (mrState.lowercase()) {
            "merged" -> true
            "closed" -> true
            else -> false
        }
    }

    /** Columns of an existing cache row needed to decide an upsert, without the JSON blob. */
    private data class ExistingRow(
        val objectBoxId: Long,
        val cachedAt: Long,
        val mrState: String,
    )

    /** An update to apply to an existing row, decided outside the write tx. */
    private data class RowUpdate(
        val objectBoxId: Long,
        val readCachedAt: Long,
        val mrState: String,
        val mrJson: String,
    )

    companion object {
        // Tolerance when comparing an MR's updatedAt with a row's cachedAt: a full-listing
        // row is skipped only when the MR predates the row's write by at least this. One
        // hour also covers a client clock running up to an hour ahead. Used only by the
        // full-listing gate in needsUpdate; a delta rewrites its rows regardless.
        private const val CLOCK_TOLERANCE_MS = 60L * 60 * 1000

        // MRs per read/write transaction pair in refreshMrsFromList.
        private const val REFRESH_BATCH_SIZE = 500

        fun create(): MergeRequestLocalSource {
            val store = com.suenara.gitlabstats.storage.Box.store
            return MergeRequestLocalSource(
                store = store,
                mrCacheStore = store.boxFor(),
                snapshotStore = store.boxFor()
            )
        }
    }
}
