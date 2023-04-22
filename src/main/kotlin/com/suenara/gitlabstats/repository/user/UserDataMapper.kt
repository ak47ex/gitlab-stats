package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.storage.UserData

class UserDataMapper {
    fun userFromData(data: UserData): User = with(data) {
        User(
            id = id,
            username = username,
            name = name,
            state = state,
            avatarUrl = avatarUrl,
            webUrl = webUrl,
        )
    }

    fun dataFromUser(user: User): UserData = with(user) {
        UserData(
            id = id,
            username = username,
            name = name,
            state = state,
            avatarUrl = avatarUrl,
            webUrl = webUrl
        )
    }
}