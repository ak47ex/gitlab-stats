@file:Suppress("RedundantSuspendModifier")

package com.suenara.gitlabstats.repository.event

import com.suenara.gitlabstats.model.UserEvent
import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.util.pagination
import com.suenara.gitlabstats.util.queryList

class UserEventRemoteSource(
    private val api: GitlabApi,
) {
    suspend fun getUserEvents(userId: Long): List<UserEvent> {
        return pagination { page, perPage ->
            api.getUserEvents(userId, page, perPage)
        }
    }

    suspend fun getUserEvents(userId: Long, query: Query): List<UserEvent> {
        return pagination { page, perPage ->
            api.getUserEvents(
                userId = userId,
                page = page,
                perPage = perPage,
                action = query.action,
                targetType = query.targetType,
                before = query.before,
                after = query.after
            )
        }
    }

    suspend fun getUserEvents(userId: Long, query: Query, page: Int, perPage: Int): List<UserEvent> {
        return api.getUserEvents(
            userId = userId,
            page = page,
            perPage = perPage,
            action = query.action,
            targetType = query.targetType,
            before = query.before,
            after = query.after
        ).queryList()
    }

    data class Query(
        val action: String? = null,
        val targetType: String? = null,
        val before: String? = null,
        val after: String? = null,
    ) {
        companion object {
            val ALL = Query()
        }
    }
}
