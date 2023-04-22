package com.suenara.gitlabstats.repository

interface ExtendedDataSource<T> : DataSource<T> {
    suspend fun find(query: String): List<T>
}