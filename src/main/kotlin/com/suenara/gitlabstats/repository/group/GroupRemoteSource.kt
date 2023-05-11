package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.network.executeFor
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.util.pagination

class GroupRemoteSource(private val api: GitlabApi) : ExtendedDataSource<Group> {
    override suspend fun getAll(): List<Group> = pagination { page, perPage ->
        api.getGroups(page, perPage)
    }

    override suspend fun getById(id: Long): Group? {
        return api.getGroup(id).executeFor()
    }

    override suspend fun find(query: String): List<Group> = pagination { page, perPage ->
        api.findGroups(query, page, perPage)
    }

    override suspend fun put(item: Group) =
        throw UnsupportedOperationException("Creating group in remote source is not available")
}