package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.util.concurrentMap
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ActionController() {
    private val actions = hashMapOf<String, Action>()
    fun register(action: Action) {
        check(!actions.containsKey(action.name)) { "Action \"${action.name}\" already registered!" }
        actions[action.name] = action
    }

    suspend fun run(declaration: JsonArray) {
        declaration.jsonArray.asFlow()
            .concurrentMap {
                val name = it.jsonObject.getValue("action").jsonPrimitive.content
                actions[name]?.run(it.jsonObject) ?: L.warn("Unsupported action \"$name\"")
            }
            .collect()
    }
}