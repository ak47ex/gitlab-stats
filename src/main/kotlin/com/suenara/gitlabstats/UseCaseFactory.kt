@file:Suppress("MemberVisibilityCanBePrivate")

package com.suenara.gitlabstats

import com.suenara.gitlabstats.usecase.*

class UseCaseFactory(private val repositoryFactory: RepositoryFactory) {

    val getReviewersInfo: GetReviewersInfo
        get() = GetReviewersInfo(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository
        )
    val getReviewersInfoByGroup: GetReviewersInfoByGroup
        get() = GetReviewersInfoByGroup(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.groupRepository,
            getReviewersInfo
        )

    val getProjectMembers: GetProjectMembers
        get() = GetProjectMembers(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository
        )

    val writeReviewersToFile: WriteReviewersToFile
        get() = WriteReviewersToFile()

    val getOpenMergeRequests: GetOpenMergeRequests
        get() = GetOpenMergeRequests(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository
        )

    val getMergedMergeRequests: GetMergedMergeRequests
        get() = GetMergedMergeRequests(
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository
        )

    // New use cases for extended statistics
    val getCommentsStats: GetCommentsStats
        get() = GetCommentsStats(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository,
            repositoryFactory.noteRepository
        )

    val getMrStatsByAuthor: GetMrStatsByAuthor
        get() = GetMrStatsByAuthor(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository
        )

    val getUserEvents: GetUserEvents
        get() = GetUserEvents(
            repositoryFactory.userRepository,
            repositoryFactory.userEventRepository.remoteSource
        )

    val getCommitStats: GetCommitStats
        get() = GetCommitStats(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.commitRepository.remoteSource
        )

    val getUser: suspend (String) -> com.suenara.gitlabstats.model.User
        get() = { username -> repositoryFactory.userRepository.find(username).first() }

    // Write to file use cases
    val writeCommentStatsToFile: WriteCommentStatsToFile
        get() = WriteCommentStatsToFile()

    val writeMrStatsToFile: WriteMrStatsToFile
        get() = WriteMrStatsToFile()

    val writeUserEventsToFile: WriteUserEventsToFile
        get() = WriteUserEventsToFile()

    val writeCommitStatsToFile: WriteCommitStatsToFile
        get() = WriteCommitStatsToFile()

    // Full user stats
    val getFullUserStats: GetFullUserStats
        get() = GetFullUserStats(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository,
            repositoryFactory.discussionRepository
        )

    fun getFullUserStats(userFilter: UserFilter): GetFullUserStats {
        return GetFullUserStats(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository,
            repositoryFactory.discussionRepository,
            userFilter = userFilter
        )
    }

    val generateUserStatsHtml: GenerateUserStatsHtml
        get() = GenerateUserStatsHtml()

    val writeFullStatsToFile: WriteFullStatsToFile
        get() = WriteFullStatsToFile()

    val findProject: suspend (String) -> List<com.suenara.gitlabstats.model.Project>
        get() = { name -> repositoryFactory.projectRepository.find(name) }

    // Review Leaderboard
    val getReviewLeaderboard: GetReviewLeaderboard
        get() = GetReviewLeaderboard(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository,
            repositoryFactory.discussionRepository
        )

    val generateReviewLeaderboardHtml: GenerateReviewLeaderboardHtml
        get() = GenerateReviewLeaderboardHtml()

    val writeLeaderboardToFile: WriteLeaderboardToFile
        get() = WriteLeaderboardToFile()

    // Developer XP
    val calculateDeveloperXP: CalculateDeveloperXP
        get() = CalculateDeveloperXP()

    // Quests
    val calculateQuests: CalculateQuests
        get() = CalculateQuests()

    // Team Achievements
    val calculateTeamAchievements: CalculateTeamAchievements
        get() = CalculateTeamAchievements()

    // Gamification Report
    val generateGamificationReport: GenerateGamificationReport
        get() = GenerateGamificationReport()

    // Site Builder
    val generateSiteIndex: GenerateSiteIndex
        get() = GenerateSiteIndex()

    val generateCommonPages: GenerateCommonPages
        get() = GenerateCommonPages()

    val injectReportNavigation: InjectReportNavigation
        get() = InjectReportNavigation()

    // Cross-Team Stats
    val aggregateCrossTeamStats: AggregateCrossTeamStats
        get() = AggregateCrossTeamStats(
            repositoryFactory.userRepository,
            repositoryFactory.projectRepository,
            repositoryFactory.mergeRequestRepository,
            repositoryFactory.discussionRepository
        )

    val generateCrossTeamHtml: GenerateCrossTeamHtml
        get() = GenerateCrossTeamHtml()
}