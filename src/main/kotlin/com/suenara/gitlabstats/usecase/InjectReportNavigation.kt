package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.ReportMetadata
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeHtml
import com.suenara.gitlabstats.usecase.html.ReportScripts
import com.suenara.gitlabstats.usecase.html.ReportStyles
import java.io.File

/**
 * Post-processes already-generated report HTML files, injecting a "jump to another report"
 * dropdown menu into each of them.
 *
 * Why post-processing and not generation-time markup: report generators run in parallel,
 * *before* `build_site` (see `Main.kt` - `build_site` is split out of the parallel batch and
 * run last), so at generation time [ReportRegistry] does not yet contain the other reports
 * that will exist by the end of the run. `build_site` is the only action that sees the full
 * registry, so it is the only place that can build cross-report navigation - by rewriting the
 * HTML files the other actions already wrote (see plan warm-yawning-kazoo.md, priority 2.4).
 *
 * Why not a client-side fetch of `.registry.json` instead: the file is dotfile-prefixed (many
 * static hosts refuse to serve it) and `fetch` does not work at all when a report is opened via
 * `file://` (no HTTP server), which is how these reports are actually viewed. Inlining the menu
 * at generation time works in both cases.
 */
class InjectReportNavigation {

    operator fun invoke(registry: ReportRegistry, outputPath: String = "reports") {
        val grouped = registry.getGroupedByProject()
        if (grouped.isEmpty()) {
            L.info("Report registry is empty, skipping navigation injection")
            return
        }

        // Sort project groups and reports within them deterministically - registry order
        // comes from a ConcurrentHashMap and is not stable across runs, and the plan
        // explicitly calls out non-deterministic report ordering as a recurring bug
        // (td-010/td-011). "Cross-Team" always sorts last, everything else alphabetically.
        val sortedGroups = grouped.toSortedMap(compareBy { if (it == "Cross-Team") "￿" else it })
            .mapValues { (_, reports) ->
                reports
                    // The "output" action parameter is not validated anywhere (td-014), so a
                    // report can carry a name that resolves outside reports/. Such an entry
                    // must not become a menu link, and there is nothing to inject into.
                    .filter { report ->
                        val safe = report.outputFileName.isNotBlank() &&
                            SAFE_OUTPUT_NAME.matches(report.outputFileName)
                        if (!safe) {
                            L.warn("Report output name is not a plain file name, excluding from navigation: ${report.outputFileName}")
                        }
                        safe
                    }
                    .sortedWith(compareBy({ it.name }, { it.outputFileName }))
            }
            .filterValues { it.isNotEmpty() }

        val allReports = sortedGroups.values.flatten()

        for (report in allReports) {
            injectIntoFile(report, sortedGroups, outputPath)
        }
    }

    private fun injectIntoFile(
        current: ReportMetadata,
        groups: Map<String, List<ReportMetadata>>,
        outputPath: String
    ) {
        val file = File(outputPath, current.htmlFilePath)

        // htmlFilePath is built from the action's "output" parameter, which nothing
        // validates (see td-014), so a value containing ".." would resolve outside the
        // reports directory and this method would rewrite an unrelated file.
        val reportsRoot = File(outputPath).canonicalFile
        if (!file.canonicalFile.toPath().startsWith(reportsRoot.toPath())) {
            L.warn("Report path escapes the reports directory, skipping: ${current.htmlFilePath}")
            return
        }

        if (!file.exists()) {
            L.warn("Report file not found on disk, skipping navigation injection: ${file.path}")
            return
        }

        val html = file.readText()
        val menuHtml = buildMenuHtml(current, groups)
        val block = "$NAV_MARKER_START\n$menuHtml\n$NAV_MARKER_END"

        val updated = when {
            html.contains(NAV_MARKER_START) && html.contains(NAV_MARKER_END) -> {
                // Idempotent re-run: replace the previously injected block instead of
                // appending another one.
                val regex = Regex(
                    Regex.escape(NAV_MARKER_START) + "[\\s\\S]*?" + Regex.escape(NAV_MARKER_END)
                )
                regex.replace(html, Regex.escapeReplacement(block))
            }
            else -> insertAfterBackLink(html, block, file)
        }

        if (updated != null) {
            file.writeText(updated)
        }
    }

    /**
     * Inserts the navigation block right after the existing "На главную" back-link anchor.
     * Every report-generating page already renders that anchor as the first thing in
     * `<body>` (see `GenerateUserStatsHtml.kt`, `GenerateReviewLeaderboardHtml.kt`,
     * `GenerateGamificationReport.kt`, `GenerateCrossTeamHtml.kt`), so it is a stable,
     * already-escaped insertion point that does not require touching any of the existing
     * layout, table, search or tooltip markup.
     */
    private fun insertAfterBackLink(html: String, block: String, file: File): String? {
        val anchorRegex = Regex("""<a href="index\.html" class="back-link">.*?</a>""")
        val match = anchorRegex.find(html)
        if (match == null) {
            L.warn("No back-link anchor found, skipping navigation injection: ${file.path}")
            return null
        }
        val insertAt = match.range.last + 1
        return html.substring(0, insertAt) + "\n" + block + html.substring(insertAt)
    }

    private fun buildMenuHtml(current: ReportMetadata, groups: Map<String, List<ReportMetadata>>): String {
        val groupsHtml = groups.entries.joinToString("\n") { (projectName, reports) ->
            val itemsHtml = reports.joinToString("\n") { report ->
                if (report.id == current.id) {
                    """<span class="report-nav-item active">${escapeHtml(report.name)}</span>"""
                } else {
                    // htmlFilePath comes from the action's "output" parameter, which is not
                    // validated anywhere (see td-014), so a quote in it would break out of
                    // the attribute.
                    """<a href="${escapeHtml(report.htmlFilePath)}" class="report-nav-item">${escapeHtml(report.name)}</a>"""
                }
            }
            """
            <div class="report-nav-group-title">${escapeHtml(projectName)}</div>
            $itemsHtml
            """.trimIndent()
        }

        return """
        <span class="report-nav">
            <button type="button" class="report-nav-toggle">📑 Другие отчёты <span>▾</span></button>
            <div class="report-nav-menu">
                $groupsHtml
            </div>
        </span>
        <style>${ReportStyles.REPORT_NAV_CSS}</style>
        <script>${ReportScripts.REPORT_NAV_TOGGLE_JS}</script>
        """.trimIndent()
    }

    private companion object {
        const val NAV_MARKER_START = "<!-- report-nav:start -->"
        const val NAV_MARKER_END = "<!-- report-nav:end -->"

        /**
         * A plain file name: letters, digits, dot, underscore, dash, and at least one
         * character that is not a dot - so "." and ".." are rejected outright.
         *
         * The pattern alone is not what stops traversal here: `htmlFilePath` appends
         * ".html" by string concatenation, and [injectIntoFile] checks the canonical path
         * before writing. Excluding all-dot names keeps the pattern honest on its own, in
         * case it is ever reused somewhere the value becomes a path component directly.
         */
        val SAFE_OUTPUT_NAME = Regex("""(?=.*[A-Za-z0-9_-])[A-Za-z0-9._-]+""")
    }
}
