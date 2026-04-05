@file:Suppress("NOTHING_TO_INLINE")

package com.suenara.gitlabstats.util

import com.suenara.gitlabstats.L
import kotlinx.coroutines.flow.*
import java.util.concurrent.atomic.AtomicInteger

inline fun <T, R> Flow<T>.concurrentMap(
    concurrency: Int = DEFAULT_CONCURRENCY,
    crossinline transformation: suspend (T) -> R
): Flow<R> = flatMapMerge(concurrency) { item ->
    flow {
        emit(transformation(item))
    }
}

/**
 * Concurrent map with progress logging.
 * Logs progress every [logInterval] items or when complete.
 */
inline fun <T, R> Flow<T>.concurrentMapWithProgress(
    concurrency: Int = DEFAULT_CONCURRENCY,
    total: Int,
    logInterval: Int = 100,
    crossinline transformation: suspend (T) -> R
): Flow<R> {
    val processed = AtomicInteger(0)
    return flatMapMerge(concurrency) { item ->
        flow {
            emit(transformation(item))
            val count = processed.incrementAndGet()
            if (count % logInterval == 0 || count == total) {
                val percent = (count * 100 / total)
                L.info("Progress: $count/$total ($percent%)")
            }
        }
    }
}

inline fun <T> Flow<Iterable<T>>.flatten(): Flow<T> = flatMapConcat { it.asFlow() }