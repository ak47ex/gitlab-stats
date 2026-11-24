package com.suenara.gitlabstats.repository

interface DataSource<T> : CacheSource<T> {
    suspend fun getAll(): List<T>
}