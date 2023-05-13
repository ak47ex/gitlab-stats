@file:Suppress("MemberVisibilityCanBePrivate")

package com.suenara.gitlabstats

import com.suenara.gitlabstats.usecase.GetProjectMembers
import com.suenara.gitlabstats.usecase.GetReviewersInfo
import com.suenara.gitlabstats.usecase.GetReviewersInfoByGroup
import com.suenara.gitlabstats.usecase.WriteReviewersToFile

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
}