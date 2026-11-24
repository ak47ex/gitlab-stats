package com.suenara.gitlabstats.repository.discussion

class DiscussionRepository(
    private val remoteSource: DiscussionRemoteSource,
    private val localSource: DiscussionLocalSource? = null
) {
    suspend fun getMrDiscussions(projectId: Long, mergeRequestIid: Long, mrState: String = "merged"): List<com.suenara.gitlabstats.model.Discussion> {
        // Try to get from cache first
        localSource?.getMrDiscussions(projectId, mergeRequestIid, mrState)?.let { cached ->
            return cached
        }

        // Fetch from API
        val discussions = remoteSource.getMrDiscussions(projectId, mergeRequestIid)

        // Cache for future use (only for merged/closed MRs)
        if (mrState.lowercase() in listOf("merged", "closed")) {
            localSource?.putMrDiscussions(mergeRequestIid, projectId, discussions, mrState)
        }

        return discussions
    }
}
