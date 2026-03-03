@file:Suppress("unused")

package com.suenara.gitlabstats.model

import com.suenara.gitlabstats.util.EnumAsIntSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Group(
    val id: Long,
    val name: String,
    val path: String,
    val description: String?,
    @SerialName("web_url") val webUrl: String,
    val visibility: Visibility,
    @SerialName("share_with_group_lock") val shareWithGroupLock: Boolean,
    @SerialName("require_two_factor_authentication") val requireTwoFactorAuthentication: Boolean,
    @SerialName("two_factor_grace_period") val twoFactorGracePeriod: Int,
    @SerialName("project_creation_level") val projectCreationLevel: ProjectCreationLevel,
    @SerialName("auto_devops_enabled") val autoDevopsEnabled: Boolean?,
    @SerialName("subgroup_creation_level") val subgroupCreationLevel: SubgroupCreationLevel,
    @SerialName("emails_disabled") val emailsDisabled: Boolean?,
    @SerialName("mentions_disabled") val mentionsDisabled: Boolean?,
    @SerialName("lfs_enabled") val lfsEnabled: Boolean,
    @SerialName("default_branch_protection") val defaultBranchProtection: DefaultBranchProtection,
    @SerialName("avatar_url") val avatarUrl: String?,
    @SerialName("request_access_enabled") val requestAccessEnabled: Boolean,
    @SerialName("full_name") val fullName: String,
    @SerialName("full_path") val fullPath: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("parent_id") val parentId: String?,
    @SerialName("ldap_cn") val ldapCn: String?,
    @SerialName("ldap_access") val ldapAccess: Role?,
    @SerialName("ldap_group_links") val ldapGroupLinks: List<LdapGroupLink> = emptyList(),
    @SerialName("marked_for_deletion_on") val markedForDeletionOn: String?,
) {
    @Serializable
    enum class Visibility {
        @SerialName("public")
        PUBLIC,
        @SerialName("internal")
        INTERNAL,
        @SerialName("private")
        PRIVATE
    }

    /**
     * 	Determine if developers can create projects in the group.
     * 	Can be noone (No one),
     * 	maintainer (users with the Maintainer role),
     * 	or developer (users with the Developer or Maintainer role).
     */
    @Serializable
    enum class ProjectCreationLevel {
        @SerialName("no_one") NO_ONE,
        @SerialName("maintainer") MAINTAINER,
        @SerialName("developer") DEVELOPER,
    }

    /**
     * Allowed to create subgroups. Can be owner (Owners), or maintainer (users with the Maintainer role).
     */
    @Serializable
    enum class SubgroupCreationLevel {
        @SerialName("owner") OWNER,
        @SerialName("maintainer") MAINTAINER,
    }

    /**
     * The default_branch_protection attribute determines
     * whether users with the Developer or Maintainer role
     * can push to the applicable default branch,
     * as described in the following enum
     */
    @Serializable(DefaultBranchProtectionSerializer::class)
    enum class DefaultBranchProtection(val intValue: Int) {
        /**
         * No protection. Users with the Developer or Maintainer role can:
         *         - Push new commits
         *         - Force push changes
         *         - Delete the branch
         */
        NO_PROTECTION(0),

        /**
         * Partial protection. Users with the Developer or Maintainer role can:
         *         - Push new commits
         */
        PARTIAL_PROTECTION(1),

        /**
         * Full protection. Only users with the Maintainer role can:
         *         - Push new commits
         */
        FULL_PROTECTION(2),

        /**
         * Protected against pushes.
         *      Users with the Maintainer role can:
         *         - Push new commits
         *         - Force push changes
         *         - Accept merge requests
         *      Users with the Developer role can:
         *         - Accept merge requests
         */
        PROTECTED_AGAINST_PUSHES(3)
    }

    private class DefaultBranchProtectionSerializer : EnumAsIntSerializer<DefaultBranchProtection>(
        "default_branch_protection",
        DefaultBranchProtection::intValue,
        { intValue -> DefaultBranchProtection.values().first { it.intValue == intValue } }
    )

    @Serializable
    data class LdapGroupLink(
        val cn: String?,
        val filter: String?,
        @SerialName("group_access") val groupAccess: Role,
        val provider: String
    )
}