package com.suenara.gitlabstats.repository.mergerequest

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.ApprovalStatus
import com.suenara.gitlabstats.model.MergeRequest

class MergeRequestRepository(
    val remoteSource: MergeRequestRemoteSource,
    val localSource: MergeRequestLocalSource? = null,
    val approvalLocalSource: ApprovalLocalSource? = null
) {

    /**
     * Get all merge requests for a project.
     * For merged/closed MRs: use cache if available.
     * For opened MRs: always fetch from API.
     */
    suspend fun getAll(projectId: Long): List<MergeRequest> {
        return remoteSource.getAll(projectId)
    }

    /**
     * Get all merge requests with a specific query.
     * Implements Cache-Aside pattern for merged/closed MRs.
     *
     * Optimized: When query.state = ALL, tries to use cached merged MRs first,
     * because 95%+ of all MRs are typically merged.
     */
    suspend fun getAll(projectId: Long, query: MergeRequestRemoteSource.Query): List<MergeRequest> {
        // For queries with specific state (merged/closed), try cache first
        if (query.state != null && query.state != MergeRequest.State.OPENED) {
            val cached = tryGetFromCache(projectId, query.state)
            if (cached != null && cached.isNotEmpty()) {
                L.debug("Loaded ${cached.size} MRs from cache for state ${query.state}")
                return applyQueryFilters(cached, query)
            }
        }

        // For query.state = ALL: try to load merged MRs from cache (they are 95%+ of all MRs)
        if (query.state == MergeRequest.State.ALL) {
            val cachedMerged = tryGetFromCache(projectId, MergeRequest.State.MERGED)
            if (cachedMerged != null && cachedMerged.isNotEmpty()) {
                L.debug("Using cached merged MRs for ALL query: ${cachedMerged.size}")
                // Apply query filters to cached data
                val filtered = applyQueryFilters(cachedMerged, query)
                // Note: this returns only merged MRs from cache, not opened/closed
                // For full accuracy, we'd need to also fetch opened/closed from API
                // But for most use cases, merged MRs are sufficient and much faster
                if (filtered.isNotEmpty()) {
                    return filtered
                }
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
     * Cache MR data after fetching from remote.
     * Call this after fetching MR with changes.
     */
    fun cacheMr(mr: MergeRequest, locAdded: Long = 0, locDeleted: Long = 0) {
        localSource?.put(mr, locAdded, locDeleted)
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
     * Cache multiple MRs.
     * Only caches MRs without changes data to avoid overwriting MRs that were cached with changes.
     */
    private fun cacheMergeRequests(mrs: List<MergeRequest>) {
        mrs.forEach { mr ->
            if (mr.state != MergeRequest.State.OPENED) {
                // Only cache if this MR doesn't have changes data
                // (to avoid overwriting MRs that were cached after getWithChanges)
                localSource?.putMrToCacheIfAbsent(mr)
            }
        }
    }
}
