package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.repository.commit.CommitRemoteSource
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserRepository

class GetCommitStats(
    private val userRepository: UserRepository,
    private val projectRepository: ProjectRepository,
    private val commitRepository: CommitRemoteSource,
) {
    suspend operator fun invoke(
        projectName: String,
        fromDate: String? = null,
        toDate: String? = null,
        authorEmail: String? = null
    ): Collection<AuthorCommitStats> {
        val projectId = projectRepository.find(projectName).first().id
        return invoke(projectId, fromDate, toDate, authorEmail)
    }

    suspend operator fun invoke(
        projectId: Long,
        fromDate: String? = null,
        toDate: String? = null,
        authorEmail: String? = null
    ): Collection<AuthorCommitStats> {
        val query = CommitRemoteSource.Query(
            since = fromDate,
            until = toDate,
            withStats = true,
            authorEmail = authorEmail
        )
        val commits = commitRepository.getProjectCommits(projectId, query)

        val statsByAuthor = mutableMapOf<String, AuthorCommitStatsBuilder>()

        commits.forEach { commit ->
            val email = commit.authorEmail
            val builder = statsByAuthor.getOrPut(email) { AuthorCommitStatsBuilder(commit.authorName, email) }
            builder.commits++
            commit.stats?.let { stats ->
                builder.additions += stats.additions
                builder.deletions += stats.deletions
            }
        }

        return statsByAuthor.map { (_, builder) ->
            AuthorCommitStats(
                authorName = builder.authorName,
                authorEmail = builder.authorEmail,
                commits = builder.commits.toLong(),
                additions = builder.additions,
                deletions = builder.deletions,
                total = builder.additions + builder.deletions
            )
        }.sortedByDescending { it.commits }
    }

    data class AuthorCommitStats(
        val authorName: String,
        val authorEmail: String,
        val commits: Long,
        val additions: Long,
        val deletions: Long,
        val total: Long
    )

    private class AuthorCommitStatsBuilder(
        val authorName: String,
        val authorEmail: String
    ) {
        var commits: Int = 0
        var additions: Long = 0
        var deletions: Long = 0
    }
}
