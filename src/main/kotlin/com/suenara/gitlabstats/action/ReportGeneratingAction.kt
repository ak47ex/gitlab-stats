package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.storage.ReportRegistry
import kotlinx.serialization.json.JsonObject

/**
 * Interface for actions that generate reports.
 * These actions can register their reports with the registry for site navigation.
 */
interface ReportGeneratingAction : Action {
    /**
     * Set the report registry for this action.
     * Called by ActionController before running the action.
     */
    fun setReportRegistry(registry: ReportRegistry) {
        // Default empty implementation - actions can override
    }
}
