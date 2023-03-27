package com.suenara.gitlabstats.model

import kotlinx.serialization.Serializable

@Serializable
data class Reference(
    val short: String,
    val relative: String,
    val full: String,
)