package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.model.UserEvent
import com.suenara.gitlabstats.repository.event.UserEventRemoteSource
import com.suenara.gitlabstats.repository.user.UserRepository

class GetUserEvents(
    private val userRepository: UserRepository,
    private val userEventRepository: UserEventRemoteSource,
) {
    suspend operator fun invoke(
        username: String,
        action: String? = null,
        targetType: String? = null,
        fromDate: String? = null,
        toDate: String? = null
    ): Pair<User, List<UserEvent>> {
        val user = userRepository.find(username).first()
        return invoke(user.id, action, targetType, fromDate, toDate)
    }

    suspend operator fun invoke(
        userId: Long,
        action: String? = null,
        targetType: String? = null,
        fromDate: String? = null,
        toDate: String? = null
    ): Pair<User, List<UserEvent>> {
        val user = userRepository.getUser(userId)
        val query = UserEventRemoteSource.Query(
            action = action,
            targetType = targetType,
            after = fromDate,
            before = toDate
        )
        val events = userEventRepository.getUserEvents(userId, query)
        return user to events
    }
}
