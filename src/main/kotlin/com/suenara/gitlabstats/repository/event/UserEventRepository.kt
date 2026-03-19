package com.suenara.gitlabstats.repository.event

import com.suenara.gitlabstats.model.UserEvent

class UserEventRepository(
    val remoteSource: UserEventRemoteSource,
) {
    suspend fun getUserEvents(userId: Long): List<UserEvent> {
        return remoteSource.getUserEvents(userId)
    }

    suspend fun getUserEvents(userId: Long, query: UserEventRemoteSource.Query): List<UserEvent> {
        return remoteSource.getUserEvents(userId, query)
    }
}
