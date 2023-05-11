package com.suenara.gitlabstats.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Error(@SerialName("error") val message: String)
