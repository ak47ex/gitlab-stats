package com.suenara.gitlabstats.repository.user

import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.ExtendedDataSource

interface UserDataSource : ExtendedDataSource<User> {
    suspend fun getProjectMembers(projectId: Long): List<User>
    suspend fun getGroupMembers(groupId: Long): List<User>
}