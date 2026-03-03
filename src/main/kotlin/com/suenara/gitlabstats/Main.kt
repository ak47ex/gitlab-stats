package com.suenara.gitlabstats

import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.usecase.GetMessengerReviewers
import com.suenara.gitlabstats.usecase.GetProjectMembers
import com.suenara.gitlabstats.usecase.GetReviewersInfo
import com.suenara.gitlabstats.usecase.WriteReviewersToFile
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

suspend fun main(args: Array<String>) {
    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }
    val projectId = requireNotNull(arguments[ArgumentsParser.Argument.PROJECT_ID]?.toLong())
    val groupId = arguments[ArgumentsParser.Argument.GROUP_ID]?.toLong()
    val exceptionHandler = ExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler(exceptionHandler)

    val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineName("IO Scope") + exceptionHandler)
    val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob() + CoroutineName("Main Scope") + exceptionHandler)
    val api = GitlabApi(url, privateToken)
    val repoFactory = RepositoryFactory(api)
    val useCaseFactory = UseCaseFactory(repoFactory)

    L.info("finish!")
}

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