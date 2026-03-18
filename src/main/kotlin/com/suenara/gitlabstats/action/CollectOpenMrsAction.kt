package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.usecase.WriteMergeRequestsToFile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class CollectOpenMrsAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "collect_open_mrs_action"

    override suspend fun run(declaration: JsonObject) {
        val userNames = requireNotNull(declaration["users"]){ "\"users\" array is required"}
            .jsonArray
            .map { it.jsonPrimitive.content }

        val projectName = requireNotNull(declaration["project"]) { "\"project\" field with name or id is required"}
            .jsonPrimitive
            .content

        val projectId = projectName.toLongOrNull()

        val mergeRequests = if (projectId != null) {
            useCaseFactory.getOpenMergeRequests(projectId, userNames)
        } else {
            useCaseFactory.getOpenMergeRequests(projectName, userNames)
        }
        WriteMergeRequestsToFile().invoke("merge_requests", mergeRequests)
    }

}