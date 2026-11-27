package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.network.ApiException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class MergeRequestRepository(
    private val remoteSource: MergeRequestRemoteSource,
    private val localSource: MergeRequestLocalSource? = null,
    private val approvalLocalSource: ApprovalLocalSource? = null
) {

    // Combined list snapshots keyed by project, memoized for this repository instance
    // (one instance per action). Windows of one action run sequentially through the
    // same instance, so they share a single cache read + delta + opened fetch. Parallel
    // actions each own an instance, so this does not deduplicate across actions - the
    // cache/marker writes handle that concurrency (see refreshMrsFromList).
    //
    // Per instance, not process-wide, on purpose: a global map would share one piece of
    // mutable state across every report run and hold the lists of every project in
    // memory for the life of the process. This one lives only as long as the action,
    // and an action that spans several projects keeps their lists only until it ends.
    private val windowedSnapshots = ConcurrentHashMap<Long, List<MergeRequest>>()

    /**
     * Get all merge requests for a project straight from the API (no caching).
     */
    suspend fun getAll(projectId: Long): List<MergeRequest> {
        return remoteSource.getAll(projectId)
    }

    /**
     * Get all merge requests with a specific query.
     *
     * Three paths, in order:
     * 1. Windowed ALL queries (state=ALL with dates and only the filters
     *    [applyQueryFilters] reproduces: dates and authorId) are
     *    served from the cached non-opened snapshot plus an `updated_after` delta and all
     *    currently opened MRs from the API; see [buildWindowedSnapshot]. When the
     *    snapshot is unavailable the query falls through to the API path.
     * 2. Queries with a specific state (merged/closed) try the cache first.
     * 3. Everything else goes to the API; non-opened results are cached along the way.
     */
    suspend fun getAll(projectId: Long, query: MergeRequestRemoteSource.Query): List<MergeRequest> {
        // Windowed ALL: cached non-opened snapshot + delta + opened. First, before the
        // state-cache branch below (state=ALL would otherwise probe the cache for the
        // non-existent "all" state).
        if (localSource != null && query.isWindowedAllQuery()) {
            loadWindowedSnapshot(projectId)?.let { return applyQueryFilters(it, query) }
            // null - snapshot unavailable, fall through to the API path below.
        }

        // For queries with specific state (merged/closed), try cache first
        if (query.state != null && query.state != MergeRequest.State.OPENED) {
            val cached = tryGetFromCache(projectId, query.state)
            if (cached != null && cached.isNotEmpty()) {
                L.debug("Loaded ${cached.size} MRs from cache for state ${query.state}")
                return applyQueryFilters(cached, query)
            }
        }

        // ALL-state queries WITHOUT date filters keep the older early-return path: serve
        // cached merged MRs directly. Windowed ALL queries (with dates) were handled by
        // the snapshot path above; a dated query skips this branch and, if the snapshot
        // was unavailable, falls through to the API - the cached merged set alone is not
        // equivalent to state=all, so it must not serve a dated query.
        if (query.state == MergeRequest.State.ALL
            && query.createdAfter == null
            && query.createdBefore == null
        ) {
            val cachedMerged = tryGetFromCache(projectId, MergeRequest.State.MERGED)
            if (cachedMerged != null && cachedMerged.isNotEmpty()) {
                L.debug("Using cached merged MRs for ALL query (no date filters): ${cachedMerged.size}")
                return cachedMerged
            }
        }

        // Fetch from API
        val remote = remoteSource.getAll(projectId, query)

        // Cache merged/closed MRs for future use
        cacheMergeRequests(remote)

        return remote
    }

    /**
     * Apply query filters to cached MRs.
     */
    private fun applyQueryFilters(mrs: List<MergeRequest>, query: MergeRequestRemoteSource.Query): List<MergeRequest> {
        return mrs.filter { mr ->
            (query.authorId == null || mr.author.id == query.authorId) &&
            (query.createdAfter == null || mr.createdAt >= query.createdAfter) &&
            (query.createdBefore == null || mr.createdAt <= query.createdBefore)
        }
    }

    /**
     * A state=ALL query with dates and only the filters [applyQueryFilters] reproduces
     * (dates and authorId). This is the exact set the snapshot path can build: the
     * non-opened cache plus delta plus opened cover every state, and client-side
     * filtering covers the dates and authorId. Any other filter (search, username,
     * approvals, merged/updated bounds, ordering) means "not windowed" so the query
     * goes to the API unchanged.
     */
    private fun MergeRequestRemoteSource.Query.isWindowedAllQuery(): Boolean =
        state == MergeRequest.State.ALL &&
            (createdAfter != null || createdBefore != null) &&
            search == null && authorUsername == null && approvedById == null && approved == null &&
            mergedAfter == null && mergedBefore == null && updatedAfter == null &&
            orderBy == null && ascendingSort == null

    /**
     * Memoized combined snapshot of a project for this repository instance.
     * Returns null when the snapshot cannot be built (caller falls back to the API).
     */
    private suspend fun loadWindowedSnapshot(projectId: Long): List<MergeRequest>? {
        windowedSnapshots[projectId]?.let { return it }
        val built = buildWindowedSnapshot(projectId) ?: return null
        // putIfAbsent in case of an unexpected parallel build on the same instance;
        // a repeated build is idempotent, so either list is fine.
        return windowedSnapshots.putIfAbsent(projectId, built) ?: built
    }

    /**
     * Build the combined list: cached non-opened MRs, all current opened MRs and the
     * delta of MRs updated since the snapshot marker. Delta updates are written back to
     * the cache before the marker moves, so a later warm run (or the next window) sees
     * them too.
     *
     * Returns null when the caller should fall back to the plain API path:
     * - the non-opened cache read fails;
     * - the delta query is rejected by the API ([ApiException]);
     * - the marker cannot be dropped before deleting undecodable cache rows.
     *
     * A full listing ([coldSnapshot]) is built instead when the snapshot marker is
     * missing, unreadable, or further in the future than allowed, and when cached rows
     * fail to decode. In the latter case the marker is dropped first, so a failed
     * listing does not leave deleted rows under a trusted marker unless a concurrent
     * writer re-installs it; the cold path runs only if that drop succeeds, otherwise
     * the method returns null and the query goes to the API.
     *
     * Dropping the marker is not synchronized with parallel delta writers: one of them
     * may re-install it via an unconditional `putListSnapshot` while the full listing is
     * still running, and a listing failure after that leaves the deleted rows under a
     * live marker. The guarantee above holds only while no concurrent action or process
     * re-installs the marker; see td-050 for the remaining race.
     *
     * Failures of the transport itself (I/O, 5xx, exhausted 429, timeout) on the opened
     * query, the delta query or the full listing are not caught here: they propagate and
     * fail the report loudly, because an incomplete MR list must not be presented as
     * complete.
     */
    private suspend fun buildWindowedSnapshot(projectId: Long): List<MergeRequest>? {
        val local = localSource ?: return null
        val now = System.currentTimeMillis()

        val markerTime = try {
            local.getListSnapshotTime(projectId)
        } catch (e: Exception) {
            L.warn("MR snapshot marker read failed project=$projectId: ${e.message}")
            null
        }
        if (markerTime == null || markerTime > now + MARKER_FUTURE_TOLERANCE_MS) {
            return coldSnapshot(projectId, local)
        }

        val cached = try {
            local.getNonOpenedMrsFromCache(projectId)
        } catch (e: Exception) {
            L.warn("MR snapshot cache read failed project=$projectId: ${e.message}")
            return null
        }
        if (cached.undecodableIds.isNotEmpty()) {
            L.warn("MR snapshot project=$projectId: ${cached.undecodableIds.size} undecodable cache row(s), refetching")
            // Drop the marker before touching the rows. The cold path below can still
            // fail (listing throws, persist returns false); with the marker gone the
            // next warm run fetches the full listing again and restores these rows.
            // This holds only while no concurrent action or process re-installs the
            // marker: a parallel delta can re-install it via putListSnapshot before the
            // listing runs, and a failure then leaves the rows behind a live marker
            // (see td-050).
            // Deleting them under a live marker would lose them for good - the delta
            // starts at the marker minus DELTA_OVERLAP_MS and never returns an MR
            // updated earlier than that.
            try {
                local.deleteListSnapshot(projectId)
            } catch (e: Exception) {
                L.warn("MR snapshot: failed to drop marker project=$projectId: ${e.message}")
                return null
            }
            try {
                local.deleteMrsFromCache(cached.undecodableIds)
            } catch (e: Exception) {
                L.warn("MR snapshot: failed to delete undecodable rows project=$projectId: ${e.message}")
            }
            return coldSnapshot(projectId, local)
        }

        // Opened first: an MR merged between the two requests is returned by the delta
        // below and overwrites the opened copy.
        val opened = remoteSource.getAll(projectId, MergeRequestRemoteSource.Query(state = MergeRequest.State.OPENED))

        // Marker on the start of the delta request; the overlap absorbs the updated_after
        // boundary, client/server clock skew and changes made during pagination.
        val deltaStartedAt = System.currentTimeMillis()
        val deltaStart = Instant.ofEpochMilli(markerTime - DELTA_OVERLAP_MS).toString()
        val delta = try {
            remoteSource.getAll(
                projectId,
                MergeRequestRemoteSource.Query(state = MergeRequest.State.ALL, updatedAfter = deltaStart)
            )
        } catch (e: ApiException) {
            L.warn("MR delta query rejected project=$projectId: ${e.message}")
            return null
        }

        // Persist the delta before moving the marker: otherwise an update would only fix
        // the current run and the next delta (starting after this MR's updatedAt) would
        // never return it again. Every row of the delta is rewritten (skipUnchangedRows =
        // false) - the delta is exactly the set of changed MRs, so a skip would drop a
        // genuine change for good once the marker moves past it.
        val persisted = try {
            local.refreshMrsFromList(delta, skipUnchangedRows = false)
        } catch (e: Exception) {
            L.warn("MR snapshot delta persist failed project=$projectId: ${e.message}")
            false
        }
        if (persisted) {
            try {
                local.putListSnapshot(projectId, deltaStartedAt)
            } catch (e: Exception) {
                L.warn("MR snapshot marker write failed project=$projectId: ${e.message}")
            }
        }

        // Priority: delta > opened > cache.
        val byId = LinkedHashMap<Long, MergeRequest>()
        cached.mergeRequests.forEach { byId[it.id] = it }
        opened.forEach { byId[it.id] = it }
        delta.forEach { byId[it.id] = it }

        L.info("MR snapshot project=$projectId cache=${cached.mergeRequests.size} opened=${opened.size} delta=${delta.size}")
        return byId.values.toList()
    }

    /**
     * Full listing of a project (the trust-building path): fetch every MR, reconcile the
     * cache against it (insert new, update stale/legacy-opened rows, remove rows of now
     * opened MRs) and, only if the cache write succeeded, record the marker at the start
     * of the listing, so the cache is known complete up to that instant.
     */
    private suspend fun coldSnapshot(projectId: Long, local: MergeRequestLocalSource): List<MergeRequest> {
        // Marker on the start of the listing: everything that changes afterwards is
        // caught by the next delta, even if pagination takes minutes.
        val startedAt = System.currentTimeMillis()
        val all = remoteSource.getAll(projectId, MergeRequestRemoteSource.Query(state = MergeRequest.State.ALL))

        // A full listing may skip rows that already match (skipUnchangedRows = true): it
        // rewrites the whole cache otherwise. A skipped row was written to the cache at
        // least CLOCK_TOLERANCE_MS after the MR's last update, so it already holds current
        // content - there is no missed change for the next delta to recover.
        val persisted = try {
            local.refreshMrsFromList(all, skipUnchangedRows = true)
        } catch (e: Exception) {
            L.warn("MR snapshot cold persist failed project=$projectId: ${e.message}")
            false
        }
        if (persisted) {
            try {
                local.putListSnapshot(projectId, startedAt)
            } catch (e: Exception) {
                L.warn("MR snapshot marker write failed project=$projectId: ${e.message}")
            }
        }

        L.info("MR snapshot project=$projectId cold: ${all.size} MRs")
        return all
    }

    suspend fun getAllWithState(projectId: Long, state: MergeRequest.State): List<MergeRequest> {
        // Try cache for merged/closed
        if (state != MergeRequest.State.OPENED) {
            val cached = tryGetFromCache(projectId, state)
            if (cached != null && cached.isNotEmpty()) {
                L.debug("Loaded ${cached.size} MRs from cache for state $state")
                return cached
            }
        }

        // Fetch from API
        val remote = remoteSource.getAll(projectId, MergeRequestRemoteSource.Query(state = state))

        // Cache merged/closed MRs
        if (state != MergeRequest.State.OPENED) {
            cacheMergeRequests(remote)
        }

        return remote
    }

    suspend fun find(projectId: Long, query: String): List<MergeRequest> {
        return remoteSource.find(projectId, query)
    }

    suspend fun getAllOpenedFromAuthor(projectId: Long, authorId: Long): List<MergeRequest> {
        // Always fetch opened MRs from API (they can change)
        return remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                authorId = authorId, state = MergeRequest.State.OPENED
            )
        )
    }

    suspend fun getAllMergedFromAuthor(projectId: Long, authorId: Long): List<MergeRequest> {
        // Try cache for merged MRs
        val cached = tryGetFromCache(projectId, MergeRequest.State.MERGED)
            ?.filter { it.author.id == authorId }

        if (cached != null && cached.isNotEmpty()) {
            L.debug("Loaded ${cached.size} merged MRs from cache for author $authorId")
            return cached
        }

        // Fetch from API
        val remote = remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                authorId = authorId, state = MergeRequest.State.MERGED
            )
        )

        cacheMergeRequests(remote)
        return remote
    }

    suspend fun getAllMerged(projectId: Long): List<MergeRequest> {
        // Try cache
        val cached = tryGetFromCache(projectId, MergeRequest.State.MERGED)
        if (cached != null && cached.isNotEmpty()) {
            L.debug("Loaded ${cached.size} merged MRs from cache")
            return cached
        }

        // Fetch from API
        val remote = remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                state = MergeRequest.State.MERGED
            )
        )

        cacheMergeRequests(remote)
        return remote
    }

    suspend fun getAllMerged(projectId: Long, page: Int, perPage: Int): List<MergeRequest> {
        // For paginated queries, we still use API but cache results
        val remote = remoteSource.getAll(
            projectId, MergeRequestRemoteSource.Query(
                state = MergeRequest.State.MERGED,
                orderBy = MergeRequestRemoteSource.Query.OrderBy.MERGED_AT,
                ascendingSort = false,
            ),
            page = page,
            perPage = perPage
        )

        cacheMergeRequests(remote)
        return remote
    }

    /**
     * Get MR with changes, using cache for merged/closed MRs.
     * Merged/closed MRs are immutable and cached permanently.
     * @param mrState - state of the MR ("merged", "closed", "opened"). Used to determine cache validity.
     */
    suspend fun getWithChanges(projectId: Long, iid: Long, mrState: String = "merged"): MergeRequest {
        // Try cache for merged/closed MRs
        if (mrState.lowercase() in listOf("merged", "closed")) {
            localSource?.getMrFromCacheByIid(projectId, iid, mrState)?.let { cached ->
                // Check if it has changes data (changes and changesCount are populated)
                if (cached.changes != null && cached.changes.isNotEmpty()) {
                    L.debug("MR !$iid with changes loaded from cache")
                    return cached
                }
            }
        }

        // Fetch from API
        return remoteSource.getWithChanges(projectId, iid).also { mr ->
            // Cache merged/closed MRs for future use (with changes data)
            if (mrState.lowercase() in listOf("merged", "closed")) {
                localSource?.putMrToCache(mr)
            }
        }
    }

    /**
     * Get approval status for an MR.
     * Uses cache for merged/closed MRs.
     */
    suspend fun getApprovalStatus(projectId: Long, mergeRequestIid: Long, mrState: String = "merged"): ApprovalStatus {
        // Try cache for merged/closed MRs
        if (mrState.lowercase() in listOf("merged", "closed")) {
            approvalLocalSource?.getApprovalStatus(projectId, mergeRequestIid, mrState)?.let { cached ->
                return cached
            }
        }

        // Fetch from API
        val approval = remoteSource.getApprovalStatus(projectId, mergeRequestIid)

        // Cache for merged/closed MRs
        if (mrState.lowercase() in listOf("merged", "closed")) {
            approvalLocalSource?.putApprovalStatus(mergeRequestIid, projectId, approval, mrState)
        }

        return approval
    }

    suspend fun getApprovesCount(projectId: Long, userId: Long): Long {
        return remoteSource.getApprovesCount(projectId, userId)
    }

    /**
     * Try to get MRs from cache.
     * Returns null if cache miss or error.
     */
    private fun tryGetFromCache(projectId: Long, state: MergeRequest.State): List<MergeRequest>? {
        if (localSource == null) return null

        return try {
            localSource.getAllMrsFromCache(projectId, state)
        } catch (e: Exception) {
            L.info("Cache error: ${e.message}")
            null
        }
    }

    /**
     * Cache non-opened MRs in a single write tx for the older API paths.
     * Opened MRs are never cached; already-cached entries are left untouched
     * (see putMrsToCacheIfAbsent), so rows that carry changes data are kept.
     */
    private fun cacheMergeRequests(mrs: List<MergeRequest>) {
        val source = localSource ?: return
        source.putMrsToCacheIfAbsent(
            mrs.filter { mr -> mr.state != MergeRequest.State.OPENED }
        )
    }

    companion object {
        // Overlap subtracted from the snapshot marker when building the delta start:
        // covers the exact updated_after boundary, client/server clock skew and changes
        // made while the previous listing paginated. Re-fetching is idempotent.
        private const val DELTA_OVERLAP_MS = 60L * 60 * 1000

        // A marker further in the future than this (skewed clock, migrated database) is
        // not trusted - the run does a full listing and rewrites the marker.
        private const val MARKER_FUTURE_TOLERANCE_MS = 60L * 60 * 1000
    }
}
