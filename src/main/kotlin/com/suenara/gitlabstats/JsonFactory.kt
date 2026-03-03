package com.suenara.gitlabstats

import kotlinx.serialization.json.Json

object JsonFactory {
    operator fun invoke(): Json {
        return Json {
            this.ignoreUnknownKeys = true
            this.isLenient = true
        }
    }
}