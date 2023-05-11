package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.storage.GroupData
import com.suenara.gitlabstats.storage.GroupData_
import io.objectbox.Box
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder

class GroupLocalSource(private val groupStorage: Box<GroupData>, private val mapper: GroupDataMapper) :
    ExtendedDataSource<Group> {
    override suspend fun getAll(): List<Group> {
        return groupStorage.all.map(mapper::groupFromData)
    }

    override suspend fun getById(id: Long): Group? {
        return groupStorage.get(id)?.let(mapper::groupFromData)
    }

    override suspend fun put(item: Group) {
        mapper.dataFromGroup(item).let {
            groupStorage.put(it)
        }
    }

    override suspend fun find(query: String): List<Group> {
        return groupStorage.query {
            contains(GroupData_.name, query, QueryBuilder.StringOrder.CASE_INSENSITIVE)
        }.find().map(mapper::groupFromData)
    }
}