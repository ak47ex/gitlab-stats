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
}