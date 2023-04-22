package com.suenara.gitlabstats

import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectDataMapper
import com.suenara.gitlabstats.repository.project.ProjectLocalSource
import com.suenara.gitlabstats.repository.project.ProjectRemoteSource
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserDataMapper
import com.suenara.gitlabstats.repository.user.UserLocalSource
import com.suenara.gitlabstats.repository.user.UserRemoteSource
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.storage.Box
import com.suenara.gitlabstats.usecase.GetProjectMembers
import com.suenara.gitlabstats.usecase.GetReviewersInfo
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

suspend fun main(args: Array<String>) {
    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }
    val projectId = requireNotNull(arguments[ArgumentsParser.Argument.PROJECT_ID]?.toInt())

    val exceptionHandler = ExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler(exceptionHandler)
    val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineName("IO Scope") + exceptionHandler)
    val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob() + CoroutineName("Main Scope") + exceptionHandler)

    val api = GitlabApi(url, privateToken)

    val userRepository = UserRepository(
        UserLocalSource(Box.userStore(), UserDataMapper()), UserRemoteSource(api)
    )
    val projectRepository = ProjectRepository(
        ProjectLocalSource(Box.projectStore(), ProjectDataMapper()), ProjectRemoteSource(api)
    )
    val mergeRequestRepository = MergeRequestRepository(MergeRequestRemoteSource(api))

    val getProjectMembers = GetProjectMembers(userRepository, projectRepository)
    val getReviewersInfo = GetReviewersInfo(userRepository, mergeRequestRepository)
}