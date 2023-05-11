@file:Suppress("MemberVisibilityCanBePrivate", "CanBeParameter")

package com.suenara.gitlabstats.network

import com.suenara.gitlabstats.model.Error

class ApiException(val error: Error, override val cause: Throwable?) :
    RuntimeException(error.message, cause)