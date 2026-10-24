package com.suenara.gitlabstats.usecase.html

/**
 * Shared CSS building blocks for report generators.
 *
 * Every generator still builds its own `<style>` block (layouts differ too much to merge
 * into one shared stylesheet), but the fragments below are byte-for-byte identical across
 * two or more generators today - verified against every existing `<style>` block before
 * extraction (see plan warm-yawning-kazoo.md, priority 2.1). Pulling them here means a
 * shared rule is edited in one place instead of N.
 *
 * Palette: the colors reused across reports live as CSS custom properties on `:root` via
 * [rootPalette], so a page can override one role - the accent, for instance, is gold on
 * the review leaderboard and purple on cross-team - while reusing the same rule bodies.
 * That indirection is the hook priority 2.5 (light theme) will build on, without redoing
 * this extraction. Values that appear only once stay inline in their generator.
 */
object ReportStyles {

    /** Universal box-model reset, identical in all six generators. */
    const val RESET_CSS = "* { box-sizing: border-box; margin: 0; padding: 0; }"

    /**
     * `:root` custom properties for the current dark palette. [accent] is the per-report
     * accent color (gold for leaderboard, purple for cross-team, etc); everything else is
     * shared across all reports today.
     */
    fun rootPalette(accent: String = "#4fc3f7"): String = """
        :root {
            --bg-gradient-dark-from: #0f0f23;
            --bg-gradient-dark-to: #1a1a3e;
            --bg-gradient-soft-from: #1a1a2e;
            --bg-gradient-soft-to: #16213e;
            --text-primary: #e0e0e0;
            --text-muted: #888;
            --accent: $accent;
        }
    """.trimIndent()

    /** Body background using the "dark" gradient preset (`#0f0f23` -> `#1a1a3e`). */
    const val BODY_DARK_CSS = """
        font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
        background: linear-gradient(135deg, var(--bg-gradient-dark-from) 0%, var(--bg-gradient-dark-to) 100%);
        color: var(--text-primary);
        min-height: 100vh;
    """

    /** Body background using the "soft" gradient preset (`#1a1a2e` -> `#16213e`). */
    const val BODY_SOFT_CSS = """
        font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
        background: linear-gradient(135deg, var(--bg-gradient-soft-from) 0%, var(--bg-gradient-soft-to) 100%);
        color: var(--text-primary);
        min-height: 100vh;
    """

    /** "&larr; На главную" back-link, identical in every generator that has one. */
    const val BACK_LINK_CSS = """
        .back-link {
            display: inline-flex;
            align-items: center;
            gap: 8px;
            color: #4fc3f7;
            text-decoration: none;
            margin-bottom: 20px;
            font-size: 14px;
        }
        .back-link:hover { text-decoration: underline; }
    """

    /**
     * Floating tooltip shown on `[data-tooltip]` hover (see [ReportScripts.TOOLTIP_HANDLER_JS]).
     * `max-width` varies per report (280px/300px) so it is set by the caller, right after
     * this fragment, inside the same `.tooltip { ... }` rule.
     */
    const val TOOLTIP_BASE_CSS = """
        .tooltip {
            position: fixed;
            background: #333;
            color: #fff;
            padding: 8px 12px;
            border-radius: 6px;
            font-size: 12px;
            z-index: 1000;
            pointer-events: none;
            line-height: 1.4;
    """

    /** Round rank badge (1st/2nd/3rd/other), identical between leaderboard-style tables. */
    const val POSITION_BADGE_CSS = """
        .position {
            width: 36px;
            height: 36px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-weight: bold;
            font-size: 14px;
        }
        .position.normal { background: rgba(255,255,255,0.1); color: #888; }
    """

    /** Shared leaderboard `<table>` chrome (border, header row, hover, cell padding). */
    const val LEADERBOARD_TABLE_CSS = """
        .leaderboard-table {
            width: 100%;
            border-collapse: collapse;
            background: rgba(255,255,255,0.03);
            border-radius: 16px;
            overflow: hidden;
            min-width: 900px;
        }
        .leaderboard-table th {
            background: rgba(255,255,255,0.05);
            padding: 15px 12px;
            text-align: left;
            font-size: 11px;
            text-transform: uppercase;
            color: #888;
            border-bottom: 1px solid rgba(255,255,255,0.1);
        }
        .leaderboard-table tr:hover {
            background: rgba(255,255,255,0.03);
        }
    """

    /**
     * Sortable column headers (see [ReportScripts.SORTABLE_TABLE_JS]): clickable `th`
     * with a direction arrow that only appears on the active sort column.
     */
    const val SORTABLE_TH_CSS = """
        th.sortable {
            cursor: pointer;
            user-select: none;
            white-space: nowrap;
        }
        th.sortable:hover { color: #ccc; }
        th.sortable .sort-arrow {
            display: inline-block;
            margin-left: 4px;
            opacity: 0.3;
        }
        th.sortable.sort-asc .sort-arrow,
        th.sortable.sort-desc .sort-arrow {
            opacity: 1;
            color: var(--accent);
        }
        th.sortable.sort-asc .sort-arrow::after { content: '▲'; }
        th.sortable.sort-desc .sort-arrow::after { content: '▼'; }
        th.sortable:not(.sort-asc):not(.sort-desc) .sort-arrow::after { content: '⇅'; }
    """

    /** Text input used for client-side search/filter (see [ReportScripts.SEARCH_FILTER_JS]). */
    const val SEARCH_INPUT_CSS = """
        .search-input {
            width: 100%;
            max-width: 320px;
            padding: 10px 14px;
            border-radius: 20px;
            border: 1px solid rgba(255,255,255,0.15);
            background: rgba(255,255,255,0.05);
            color: var(--text-primary);
            font-size: 14px;
            outline: none;
            transition: border-color 0.2s;
        }
        .search-input::placeholder { color: #888; }
        .search-input:focus { border-color: var(--accent); }
    """

    /**
     * Pill-style tab row for switching between in-page interval slices
     * (see [ReportScripts.INTERVAL_TABS_JS]). The active tab gets the accent gradient;
     * generators override colors via their own `.tab.active` rule when needed.
     */
    const val TABS_CSS = """
        .tabs-container {
            max-width: 1200px;
            margin: 0 auto 20px;
        }
        .tabs {
            display: flex;
            gap: 10px;
            justify-content: center;
            margin-bottom: 20px;
            flex-wrap: wrap;
        }
        .tab {
            padding: 10px 24px;
            background: rgba(255,255,255,0.05);
            border: 1px solid rgba(255,255,255,0.1);
            border-radius: 25px;
            cursor: pointer;
            font-size: 14px;
            transition: all 0.2s;
        }
        .tab:hover { background: rgba(255,255,255,0.1); }
        .tab.active {
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            color: #fff;
            border-color: transparent;
        }
    """

    /** Summary stat cards row (used by leaderboard and cross-team summary sections). */
    const val SUMMARY_SECTION_CSS = """
        .summary-grid {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
            gap: 15px;
        }
        .summary-card {
            background: rgba(255,255,255,0.05);
            border-radius: 12px;
            padding: 20px;
            text-align: center;
            border: 1px solid rgba(255,255,255,0.1);
        }
        .summary-label {
            font-size: 12px;
            color: #888;
            margin-top: 4px;
        }
    """

    /**
     * `<img>` sizing for an avatar container, e.g. `avatarImgCss(".user-avatar")`.
     *
     * Takes the container selector rather than exposing a bare `img { ... }` block: the
     * rule must stay scoped to avatars, and a caller that forgot to prepend the container
     * would silently restyle every image on the page.
     */
    fun avatarImgCss(containerSelector: String): String = """
        $containerSelector img {
            width: 100%;
            height: 100%;
            border-radius: 50%;
            object-fit: cover;
        }
    """

    /**
     * Cross-report navigation dropdown, injected into every generated report page by
     * [com.suenara.gitlabstats.usecase.InjectReportNavigation] after `build_site` runs.
     * Sits next to the existing "На главную" back-link, so it shares its font size and
     * vertical rhythm rather than introducing a second visual language for navigation.
     */
    const val REPORT_NAV_CSS = """
        .report-nav {
            display: inline-block;
            position: relative;
            margin-bottom: 20px;
            margin-left: 12px;
            font-size: 14px;
        }
        .report-nav-toggle {
            display: inline-flex;
            align-items: center;
            gap: 6px;
            color: var(--accent);
            background: rgba(255,255,255,0.05);
            border: 1px solid rgba(255,255,255,0.15);
            border-radius: 20px;
            padding: 6px 14px;
            cursor: pointer;
            font-size: 14px;
        }
        .report-nav-toggle:hover { background: rgba(255,255,255,0.08); }
        .report-nav-menu {
            display: none;
            position: absolute;
            top: 100%;
            left: 0;
            margin-top: 6px;
            min-width: 280px;
            max-height: 60vh;
            overflow-y: auto;
            background: #1a1a2e;
            border: 1px solid rgba(255,255,255,0.15);
            border-radius: 10px;
            padding: 10px;
            z-index: 100;
            box-shadow: 0 8px 24px rgba(0,0,0,0.4);
        }
        .report-nav.open .report-nav-menu { display: block; }
        .report-nav-group-title {
            font-size: 11px;
            text-transform: uppercase;
            letter-spacing: 0.5px;
            color: var(--text-muted);
            padding: 8px 8px 4px;
        }
        .report-nav-item {
            display: block;
            padding: 6px 8px;
            border-radius: 6px;
            color: var(--text-primary);
            text-decoration: none;
            font-size: 13px;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
        }
        .report-nav-item:hover { background: rgba(255,255,255,0.08); }
        .report-nav-item.active {
            color: var(--accent);
            font-weight: bold;
            cursor: default;
            background: rgba(255,255,255,0.05);
        }
    """
}
