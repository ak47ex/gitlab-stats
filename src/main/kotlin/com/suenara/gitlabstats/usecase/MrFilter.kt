package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest

/**
 * Filter for excluding specific MRs from statistics.
 * Can be extended with additional rules as needed.
 */
interface MrFilter {
    fun shouldExclude(mr: MergeRequest): Boolean
}

/**
 * Default filter that excludes:
 * - Cherry-pick MRs (title contains "cherry-pick" or "Cherry-pick")
 * - Release branch merges to master/dev (release/ONEME-XXXXX/xx.yy.zz pattern)
 */
class DefaultMrFilter : MrFilter {

    override fun shouldExclude(mr: MergeRequest): Boolean {
        return isCherryPick(mr) || isReleaseMerge(mr)
    }

    private fun isCherryPick(mr: MergeRequest): Boolean {
        val title = mr.title.lowercase()
        return title.contains("cherry-pick") ||
               title.contains("cherry pick") ||
               title.contains("cherrypick")
    }

    private fun isReleaseMerge(mr: MergeRequest): Boolean {
        // Pattern: release/ONEME-XXXXX/xx.yy.zz
        val releaseBranchPattern = Regex("""release/[A-Z]+-\d+/\d+\.\d+\.\d+""", RegexOption.IGNORE_CASE)

        val isReleaseSource = releaseBranchPattern.matches(mr.sourceBranch)
        val isReleaseTarget = releaseBranchPattern.matches(mr.targetBranch)

        // Exclude if merging FROM release branch TO master or dev
        val isTargetMasterOrDev = mr.targetBranch.equals("master", ignoreCase = true) ||
                                   mr.targetBranch.equals("main", ignoreCase = true) ||
                                   mr.targetBranch.equals("dev", ignoreCase = true) ||
                                   mr.targetBranch.equals("develop", ignoreCase = true)

        return (isReleaseSource || isReleaseTarget) && isTargetMasterOrDev
    }
}

/**
 * Composite filter that combines multiple filters.
 */
class CompositeMrFilter(
    private val filters: List<MrFilter>
) : MrFilter {
    override fun shouldExclude(mr: MergeRequest): Boolean {
        return filters.any { it.shouldExclude(mr) }
    }
}
