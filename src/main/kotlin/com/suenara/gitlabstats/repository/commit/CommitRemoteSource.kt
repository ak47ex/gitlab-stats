@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.commit

import com.suenara.gitlabstats.model.Commit
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.util.pagination
import com.suenara.gitlabstats.util.queryList

class CommitRemoteSource(
    private val api: GitlabApi,
) {
    suspend fun getProjectCommits(projectId: Long): List<Commit> {
        return pagination { page, perPage ->
            api.getProjectCommits(projectId, page, perPage)
        }
    }

    suspend fun getProjectCommits(projectId: Long, query: Query): List<Commit> {
        return pagination { page, perPage ->
            api.getProjectCommits(
                projectId = projectId,
                page = page,
                perPage = perPage,
                refName = query.refName,
                since = query.since,
                until = query.until,
                withStats = query.withStats
            )
        }
    }

    suspend fun getProjectCommits(projectId: Long, query: Query, page: Int, perPage: Int): List<Commit> {
        return api.getProjectCommits(
            projectId = projectId,
            page = page,
            perPage = perPage,
            refName = query.refName,
            since = query.since,
            until = query.until,
            withStats = query.withStats
        ).queryList()
    }

    data class Query(
        val refName: String? = null,
        val since: String? = null,
        val until: String? = null,
        val withStats: Boolean = true,
        val authorEmail: String? = null,
    ) {
        companion object {
            val ALL = Query()
        }
    }
}
