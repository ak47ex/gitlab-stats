package com.suenara.gitlabstats.repository.project

import com.suenara.gitlabstats.model.Project
import com.suenara.gitlabstats.storage.ProjectData

class ProjectDataMapper {
    fun projectFromData(data: ProjectData): Project = with(data) {
        Project(
            id = id,
            name = name,
            description = description,
            path = path
        )
    }

    fun dataFromProject(project: Project): ProjectData = with(project) {
        ProjectData(
            id = id,
            name = name,
            description = description,
            path = path
        )
    }
}