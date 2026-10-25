package com.suenara.gitlabstats.usecase.html

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.model.IntervalWindow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Per-interval payload for the shared interval-switching script
 * (see [ReportScripts.INTERVAL_TABS_JS]): `text` values are assigned via textContent,
 * `html` values (pre-rendered page markup) via innerHTML.
 */
@Serializable
data class IntervalTabData(
    val text: Map<String, String>,
    val html: Map<String, String> = emptyMap()
)

/**
 * Shared markup for the interval tab row (see [ReportStyles.TABS_CSS] for the styles and
 * [ReportScripts.INTERVAL_TABS_JS] for the switching script). Used by every generator
 * with in-page interval slices, so the tab markup is defined once instead of drifting
 * between generators.
 */
object IntervalTabsHtml {

    private val json = JsonFactory()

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

    /**
     * Serializes the per-interval payload into a string safe to inline as the
     * `intervalData` JS object in a `<script>` block (see [escapeJsonForInlineScript]).
     * Always use this instead of hand-building a JS object literal: the html values
     * contain GitLab-controlled markup, and a JS template literal would let a backtick
     * or ${ in a display name break out of the string - escapeHtml alone does not
     * cover those characters.
     */
    fun intervalDataJs(data: Map<String, IntervalTabData>): String =
        HtmlEscaping.escapeJsonForInlineScript(json.encodeToString(data))
}
