package com.suenara.gitlabstats.repository.discussion

class DiscussionRepository(
    val remoteSource: DiscussionRemoteSource
) {
    suspend fun getMrDiscussions(projectId: Long, mergeRequestIid: Long): List<com.suenara.gitlabstats.model.Discussion> {
        return remoteSource.getMrDiscussions(projectId, mergeRequestIid)
    }
}
