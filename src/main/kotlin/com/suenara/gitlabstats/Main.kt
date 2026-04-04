package com.suenara.gitlabstats

import com.suenara.gitlabstats.action.*
import com.suenara.gitlabstats.network.GitlabApi
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.jsonArray
import java.io.File

suspend fun main(args: Array<String>) {
    L.info("\nApplication launched!")

    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }

    val api = GitlabApi(url, privateToken)
    val repoFactory = RepositoryFactory(api)
    val useCaseFactory = UseCaseFactory(repoFactory)

    val actionController = ActionController().apply {
        register(PrintReviewersAction(useCaseFactory))
//        register(PrintReviewersRetrospectivelyAction(useCaseFactory))
//        register(CollectSummaryAction())
//        register(CollectOpenMrsAction(useCaseFactory))
        // New actions for extended statistics
        register(CollectCommentsAction(useCaseFactory))
        register(CollectMrStatsAction(useCaseFactory))
        register(CollectUserEventsAction(useCaseFactory))
        register(CollectCommitStatsAction(useCaseFactory))
        register(GenerateUserStatsReportAction(useCaseFactory))
        register(GenerateReviewLeaderboardAction(useCaseFactory))
        // LLM-powered reports
        register(GenerateLLMReportAction(useCaseFactory))
        // Gamification reports
        register(GenerateGamificationReportAction(useCaseFactory))
    }

    val json = File(arguments[ArgumentsParser.Argument.ACTIONS]!!).inputStream().let {
        JsonFactory().decodeFromStream<JsonElement>(it)
    }
    Environment.IO_SCOPE.launch {
        actionController.run(json.jsonArray)
    }.join()

    L.info("Application finished!")
}
