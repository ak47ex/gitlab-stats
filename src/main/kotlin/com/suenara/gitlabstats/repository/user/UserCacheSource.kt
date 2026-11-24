package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.LocalCacheSource

interface UserCacheSource : LocalCacheSource<User> {
    suspend fun find(query: String): List<User>
}
