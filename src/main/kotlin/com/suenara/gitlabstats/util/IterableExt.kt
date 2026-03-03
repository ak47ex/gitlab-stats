package com.suenara.gitlabstats.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlin.coroutines.coroutineContext

suspend fun <T, R> Iterable<T>.asyncMap(block: suspend (T) -> R): List<R> {
    val scope = CoroutineScope(coroutineContext)
    return map { scope.async { block(it) } }.map { it.await() }
}