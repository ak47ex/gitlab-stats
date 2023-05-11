package com.suenara.gitlabstats.repository.group

import com.suenara.gitlabstats.model.Group
import com.suenara.gitlabstats.model.Role
import com.suenara.gitlabstats.storage.GroupData

class GroupDataMapper {
    fun groupFromData(data: GroupData): Group = with(data) {
        Group(
            id = id,
            name = name,
            description = description,
            path = path,
            webUrl = webUrl,
            avatarUrl = avatarUrl,
            fullName = fullName,
            fullPath = fullPath,
            //next fake data only because of limited persisting data
            visibility = Group.Visibility.INTERNAL,
            shareWithGroupLock = false,
            requireTwoFactorAuthentication = false,
            twoFactorGracePeriod = -1,
            projectCreationLevel = Group.ProjectCreationLevel.NO_ONE,
            autoDevopsEnabled = null,
            subgroupCreationLevel = Group.SubgroupCreationLevel.OWNER,
            emailsDisabled = null,
            mentionsDisabled = null,
            lfsEnabled = false,
            defaultBranchProtection = Group.DefaultBranchProtection.NO_PROTECTION,
            requestAccessEnabled = false,
            createdAt = "",
            parentId = null,
            ldapCn = "",
            ldapAccess = Role.NO_ACCESS,
            ldapGroupLinks = emptyList(),
            markedForDeletionOn = null,
        )
    }

    fun dataFromGroup(project: Group): GroupData = with(project) {
        GroupData(
            id = id,
            name = name,
            description = description,
            path = path,
            avatarUrl = avatarUrl,
            fullName = fullName,
            fullPath = fullPath,
            webUrl = webUrl,
        )
    }
}