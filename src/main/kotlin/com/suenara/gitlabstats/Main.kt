package com.suenara.gitlabstats

import com.suenara.gitlabstats.action.*
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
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

    // Create report registry
    val reportRegistry = ReportRegistry()

    val actionController = ActionController(reportRegistry).apply {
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
        // Cross-team aggregation
        register(AggregateCrossTeamStatsAction(useCaseFactory))
        // Site builder
        register(BuildSiteAction(useCaseFactory))
    }

    val json = File(arguments[ArgumentsParser.Argument.ACTIONS]!!).inputStream().let {
        JsonFactory().decodeFromStream<JsonElement>(it)
    }

    // Separate build_site action from others - it must run last
    val allActions = json.jsonArray
    val buildSiteActions = JsonArray(allActions.filter {
        it.jsonObject["action"]?.jsonPrimitive?.content == "build_site"
    })
    val otherActions = JsonArray(allActions.filter {
        it.jsonObject["action"]?.jsonPrimitive?.content != "build_site"
    })

    // Run all actions except build_site in parallel
    if (otherActions.isNotEmpty()) {
        L.info("Running ${otherActions.size} report actions...")
        Environment.IO_SCOPE.launch {
            actionController.run(otherActions)
        }.join()
    }

    // Save report registry before building site
    reportRegistry.saveToFile(File("reports/.registry.json"))

    // Run build_site actions sequentially after all reports are done
    if (buildSiteActions.isNotEmpty()) {
        L.info("Running site builder...")
        Environment.IO_SCOPE.launch {
            actionController.run(buildSiteActions)
        }.join()
    }

    L.info("Application finished!")
}
