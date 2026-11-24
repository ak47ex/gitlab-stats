package com.suenara.gitlabstats.repository

interface CacheSource<T> {
    suspend fun getById(id: Long): T?
    suspend fun put(item: T)
}
