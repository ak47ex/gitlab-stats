package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.ExtendedDataSource
import com.suenara.gitlabstats.repository.LocalCacheSource

/**
 * Remote side of user data: fetching project/group members is a GitLab API
 * capability, implemented by the remote source only.
 */
interface UserDataSource : ExtendedDataSource<User> {
    suspend fun getProjectMembers(projectId: Long): List<User>
    suspend fun getGroupMembers(groupId: Long): List<User>
}

interface UserCacheSource : LocalCacheSource<User> {
    suspend fun find(query: String): List<User>
}