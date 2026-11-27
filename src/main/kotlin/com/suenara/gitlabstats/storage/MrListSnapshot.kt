package com.suenara.gitlabstats.storage

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id

/**
 * Marks the moment from which the merge request cache is guaranteed to hold every
 * non-opened MR of a project.
 *
 * [completeAt] is the start of a listing - a full listing or a warm `updated_after`
 * delta, whichever last rewrote the non-opened cache. Both writers record it only
 * after their cache write succeeds, so the marker never runs ahead of the cached
 * content: everything that changed after that instant is fetched again by an
 * `updated_after` delta.
 *
 * One row per project ([projectId] is the id). No row means the cache is not trusted
 * yet and the next run does a full listing before writing the marker.
 */
@Entity
data class MrListSnapshot(
    @Id(assignable = true) var projectId: Long = 0,
    var completeAt: Long = 0,
)
