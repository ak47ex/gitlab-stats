package com.suenara.gitlabstats

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

object Environment {
    private val exceptionHandler = ExceptionHandler()
    private val mainExecutor = Executors.newSingleThreadScheduledExecutor {
        Thread(it, "main").apply {
            uncaughtExceptionHandler = exceptionHandler
        }
    }


    val IO_SCOPE = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineName("IO Scope") + exceptionHandler)
    val MAIN_SCOPE =
        CoroutineScope(mainExecutor.asCoroutineDispatcher() + SupervisorJob() + CoroutineName("Main Scope") + exceptionHandler)

    init {
        Thread.setDefaultUncaughtExceptionHandler(exceptionHandler)
    }
}
