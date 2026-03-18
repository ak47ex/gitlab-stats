package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.util.StopWatch
import com.suenara.gitlabstats.util.asyncMap
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GetMergedMergeRequests(
    private val projectRepo: ProjectRepository,
    private val mergeRequestsRepo: MergeRequestRepository,
) {

    suspend operator fun invoke(projectId: Long, fromDate: String = "", toDate: String = ""): Map<String, Map<User, Int>> {
        val from = if (fromDate.isBlank()) {
            LocalDate.MIN
        } else {
            LocalDate.parse(fromDate, DateTimeFormatter.ISO_LOCAL_DATE)
        }
        val to = if (toDate.isBlank()) {
            LocalDate.MAX
        } else {
            LocalDate.parse(toDate, DateTimeFormatter.ISO_LOCAL_DATE)
        }
        return load(
            projectId = projectId,
            fromDate = from,
            toDate = to,
        )
    }
    suspend operator fun invoke(project: String, fromDate: String = "", toDate: String = ""): Map<String, Map<User, Int>> {
        val from = if (fromDate.isBlank()) {
            LocalDate.MIN
        } else {
            LocalDate.parse(fromDate, DateTimeFormatter.ISO_LOCAL_DATE)
        }
        val to = if (toDate.isBlank()) {
            LocalDate.MAX
        } else {
            LocalDate.parse(toDate, DateTimeFormatter.ISO_LOCAL_DATE)
        }

        val project = projectRepo.find(project).first()
        return load(
            projectId = project.id,
            fromDate = from,
            toDate = to,
        )
    }

    private suspend fun load(projectId: Long, fromDate: LocalDate, toDate: LocalDate): Map<String, Map<User, Int>> {
        val map = sortedMapOf<String, MutableMap<User, Int>>()
        fun increment(date: String, user: User) {
            synchronized(this) {
                map.getOrPut(date) { mutableMapOf() }
                    .compute(user) { _, value ->
                        value?.plus(1) ?: 1
                    }
            }
        }
        val perPage = 40
        var page = 1
        val stopWatch = StopWatch()
        while (true) {
            stopWatch.start()
            val requests = mergeRequestsRepo.getAllMerged(projectId, page, perPage)
            stopWatch.stop()
            L.info("getAllMerged done for ${stopWatch.total(TimeUnit.MILLISECONDS)}ms")

            val isDateOverhead = AtomicBoolean(false)
            requests.asyncMap { mr ->
                val mergedAt = requireNotNull(mr.mergedAt) { "There is should not be merged requests without \"merged_at\" field!"}
                val dateTime = OffsetDateTime.parse(mergedAt).toLocalDate()
                if (dateTime !in fromDate..toDate) {
                    if (dateTime < fromDate) {
                        isDateOverhead.set(true)
                    }
                    return@asyncMap
                }
                val date = dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE)
                val stopWatch = StopWatch().apply { start() }
                val approvedBy = mergeRequestsRepo.getApprovalStatus(projectId, mr.iid).approvedBy
                stopWatch.stop()
                L.info("approvalStatus done for ${stopWatch.total(TimeUnit.MILLISECONDS)}ms")

                approvedBy.forEach { user ->
                    increment(date, user)
                }
            }
            if (isDateOverhead.get()) {
                break
            }
            page++
        }

        return map
    }
}