package com.suenara.gitlabstats.repository.commit

import com.suenara.gitlabstats.model.Commit

class CommitRepository(
    val remoteSource: CommitRemoteSource,
) {
    suspend fun getProjectCommits(projectId: Long): List<Commit> {
        return remoteSource.getProjectCommits(projectId)
    }

    suspend fun getProjectCommits(projectId: Long, query: CommitRemoteSource.Query): List<Commit> {
        val allCommits = remoteSource.getProjectCommits(projectId, query)
        return if (query.authorEmail != null) {
            allCommits.filter { it.authorEmail == query.authorEmail }
        } else {
            allCommits
        }
    }
}
