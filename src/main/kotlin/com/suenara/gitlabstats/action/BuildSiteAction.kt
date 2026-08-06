package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.serialization.json.*
import java.io.File

/**
 * Action to build the complete site with navigation and common pages.
 *
 * JSON configuration:
 * {
 *   "action": "build_site",
 *   "site_title": "Team Statistics Portal"  // optional, default shown
 * }
 *
 * Output:
 * - index.html with navigation by projects
 * - badges.html with badge reference
 * - quests.html with quest reference
 * - team-achievements.html with team achievements reference
 * - a "jump to another report" dropdown injected into every report file already written
 *   by the other actions (see [com.suenara.gitlabstats.usecase.InjectReportNavigation])
 *
 * Note: Cross-team reports are added by aggregate_cross_team_stats action.
 */
class BuildSiteAction(
    private val useCaseFactory: UseCaseFactory
) : ReportGeneratingAction {
    override val name: String = "build_site"

    private var reportRegistry: ReportRegistry? = null

    override fun setReportRegistry(registry: ReportRegistry) {
        this.reportRegistry = registry
    }

    override suspend fun run(declaration: JsonObject) {
        val siteTitle = declaration["site_title"]?.jsonPrimitive?.content ?: "Team Statistics Portal"
        L.info("Building site: $siteTitle")

        // Use the shared registry (set by ActionController)
        val registry = reportRegistry
        if (registry == null) {
            L.warn("Report registry not available, cannot build site")
            return
        }

        L.info("Found ${registry.size} reports in registry")

        // Generate index.html
        L.info("Generating index.html...")
        useCaseFactory.generateSiteIndex(registry, siteTitle)

        // Generate common pages
        L.info("Generating common reference pages...")
        useCaseFactory.generateCommonPages()

        // Inject cross-report navigation into already generated report pages. Must run
        // after all other actions (registry is only complete at this point).
        L.info("Injecting cross-report navigation...")
        useCaseFactory.injectReportNavigation(registry)

        L.info("Site built successfully! Open reports/index.html to view.")
    }
}
