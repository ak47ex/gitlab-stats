package com.suenara.gitlabstats

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import java.lang.Thread.UncaughtExceptionHandler
import kotlin.coroutines.CoroutineContext

class ExceptionHandler : UncaughtExceptionHandler, CoroutineExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        L.error("Exception handled in [${t.name}]", e)
        e.printStackTrace()
    }

    override val key: CoroutineContext.Key<*> = CoroutineExceptionHandler

    override fun handleException(context: CoroutineContext, exception: Throwable) {
        L.error("Exception handled in ${context[CoroutineName]}", exception, context)
        exception.printStackTrace()
    }
}