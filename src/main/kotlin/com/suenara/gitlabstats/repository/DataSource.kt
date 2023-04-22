package com.suenara.gitlabstats.repository

interface DataSource<T> {
    suspend fun getAll(): List<T>
    suspend fun getById(id: Long): T?
    suspend fun put(item: T)
}