package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User

/**
 * Filter for excluding specific users from statistics.
 * Can be used to filter out bots, service accounts, etc.
 */
interface UserFilter {
    fun shouldExclude(user: User): Boolean
}

/**
 * Filter that excludes users by their username.
 * Useful for filtering out bots and service accounts.
 *
 * Also excludes users matching bot username patterns:
 * - Contains "_bot_" (GitLab project bots)
 * - Ends with "-bot" or "_bot"
 */
class BotUserFilter(
    private val botUsernames: Set<String> = DEFAULT_BOT_USERNAMES
) : UserFilter {

    override fun shouldExclude(user: User): Boolean {
        val username = user.username
        // Check explicit bot usernames
        if (username in botUsernames) return true

        // Check bot patterns
        if (username.contains("_bot_")) return true
        if (username.endsWith("-bot") || username.endsWith("_bot")) return true

        return false
    }

    companion object {
        val DEFAULT_BOT_USERNAMES: Set<String> = setOf(
            "gitlab-oneme-infra"
        )
    }
}

/**
 * Composite filter that combines multiple user filters.
 */
class CompositeUserFilter(
    private val filters: List<UserFilter>
) : UserFilter {
    override fun shouldExclude(user: User): Boolean {
        return filters.any { it.shouldExclude(user) }
    }
}

/**
 * Filter that excludes no users (passthrough).
 */
class NoOpUserFilter : UserFilter {
    override fun shouldExclude(user: User): Boolean = false
}

/**
 * Filter that only allows users from a whitelist.
 * Users not in the whitelist are excluded.
 */
class WhitelistUserFilter(
    private val allowedUsernames: Set<String>
) : UserFilter {
    override fun shouldExclude(user: User): Boolean {
        return user.username !in allowedUsernames
    }
}
