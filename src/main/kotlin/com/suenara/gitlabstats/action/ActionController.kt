package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.util.concurrentMap
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ActionController(
    private val reportRegistry: ReportRegistry? = null
) {
    private val actions = hashMapOf<String, Action>()
    fun register(action: Action) {
        check(!actions.containsKey(action.name)) { "Action \"${action.name}\" already registered!" }
        actions[action.name] = action

        // Set report registry for report-generating actions
        if (action is ReportGeneratingAction && reportRegistry != null) {
            action.setReportRegistry(reportRegistry)
        }
    }

    suspend fun run(declaration: JsonArray) {
        declaration.jsonArray.asFlow()
            .concurrentMap {
                val name = it.jsonObject.getValue("action").jsonPrimitive.content
                val action = actions[name]
                if (action != null) {
                    // Ensure registry is set for report-generating actions
                    if (action is ReportGeneratingAction && reportRegistry != null) {
                        action.setReportRegistry(reportRegistry)
                    }
                    action.run(it.jsonObject)
                } else {
                    L.warn("Unsupported action \"$name\"")
                }
            }
            .collect()
    }
}