@file:Suppress("unused")

package com.suenara.gitlabstats.model

import com.suenara.gitlabstats.util.EnumAsIntSerializer
import kotlinx.serialization.Serializable

@Serializable(RoleSerializer::class)
enum class Role(val accessLevel: Int) {
    NO_ACCESS(0),
    MINIMAL_ACCESS(5),
    GUEST(10),
    REPORTER(20),
    DEVELOPER(30),
    MAINTAINER(40),
    OWNER(50),
}

private class RoleSerializer : EnumAsIntSerializer<Role>(
    "RoleSerializer",
    Role::accessLevel,
    { intValue -> Role.values().first { it.accessLevel == intValue } }
)