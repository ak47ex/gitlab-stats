package com.suenara.gitlabstats.usecase.html

import com.suenara.gitlabstats.model.IntervalWindow

/**
 * Shared markup for the interval tab row (see [ReportStyles.TABS_CSS] for the styles and
 * [ReportScripts.INTERVAL_TABS_JS] for the switching script). Used by every generator
 * with in-page interval slices, so the tab markup is defined once instead of drifting
 * between generators.
 */
object IntervalTabsHtml {

    /**
     * Renders the tab row for [windows]; the tab whose interval id equals [defaultId]
     * starts active.
     *
     * @param showIfSingle the leaderboard always shows the row (even for a single retro
     *   CUSTOM window, so the window title stays visible); user stats and gamification
     *   hide it when there is nothing to switch.
     */
    fun generateIntervalTabs(
        windows: List<IntervalWindow>,
        defaultId: String,
        showIfSingle: Boolean = false
    ): String {
        if (windows.size <= 1 && !showIfSingle) return ""
        val tabs = windows.joinToString("\n") { window ->
            val activeClass = if (window.interval.id == defaultId) " active" else ""
            val id = window.interval.id
            """<div class="tab$activeClass" data-interval-tab="$id" onclick="showInterval('$id')">${window.interval.title}</div>"""
        }
        return """
        <div class="tabs-container">
            <div class="tabs">
                $tabs
            </div>
        </div>
        """
    }
}
