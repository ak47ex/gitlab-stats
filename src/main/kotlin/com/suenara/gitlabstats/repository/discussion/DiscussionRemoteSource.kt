@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.discussion

import com.suenara.gitlabstats.model.Discussion
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.util.pagination

class DiscussionRemoteSource(
    private val api: GitlabApi,
) {
    suspend fun getMrDiscussions(projectId: Long, mergeRequestIid: Long): List<Discussion> {
        return pagination { page, perPage ->
            api.getMrDiscussions(projectId, mergeRequestIid, page, perPage)
        }
    }
}
