@file:Suppress("NOTHING_TO_INLINE")

package com.suenara.gitlabstats.util

import kotlinx.coroutines.flow.DEFAULT_CONCURRENCY
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow

inline fun <T, R> Flow<T>.concurrentMap(
    concurrency: Int = DEFAULT_CONCURRENCY,
    crossinline transformation: suspend (T) -> R
): Flow<R> = flatMapMerge(concurrency) { item ->
    flow {
        emit(transformation(item))
    }
}

inline fun <T> Flow<Iterable<T>>.flatten(): Flow<T> = flatMapConcat { it.asFlow() }