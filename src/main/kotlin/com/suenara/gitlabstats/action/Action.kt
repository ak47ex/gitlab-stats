package com.suenara.gitlabstats.action

import kotlinx.serialization.json.JsonObject

interface Action {
    val name: String

    suspend fun run(declaration: JsonObject)
}