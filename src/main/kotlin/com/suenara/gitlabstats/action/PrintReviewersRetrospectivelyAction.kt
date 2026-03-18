package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.usecase.GetReviewersInfo
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 *     "name": "My reviewers", //optional
 *     "action": "print_reviewers",
 *     "project": "project name" or 123,
 *     "group": ["group#2", "group#1"] or "group#1" or 5, //optional
 *     "users": ["v.vasin"] or "v.vasin" or 384, //optional
 *     "from_date": "", //optional ISO-8601 date format e.g. 2023-12-23
*      "to_date": "optional" //optional ISO-8601 date format e.g. 2023-12-23
 *     "output": "some-prefix" //if empty — print in logs
 */
class PrintReviewersRetrospectivelyAction(private val useCaseFactory: UseCaseFactory) : Action  {
    override val name: String = "print_reviewers_retrospectively"

    private val configuration = Array(Index.values().size) { Type.EMPTY }
    override suspend fun run(declaration: JsonObject) = PrintReviewersRetrospectivelyAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val name = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${name ?: this.name}")

        val project =
            requireNotNull(declaration["project"]) { "\"project\" is required for action. It could be id: Int or name: String" }
        val group = declaration["group"]
        val output = declaration["output"]?.jsonPrimitive?.content

        val projectArray = project.array(Index.PROJECT)
        val projectPrimitive = requireNotNull(project.primitive(Index.PROJECT))

        val groupArray = group.array(Index.GROUP)
        val groupPrimitive = group.primitive(Index.GROUP)

        val users = declaration["users"]
        val usersArray = users.array(Index.USERS)
        val usersPrimitive = users.primitive(Index.USERS)

        val fromDate = declaration["from_date"]?.jsonPrimitive?.content.orEmpty()
        val toDate = declaration["to_date"]?.jsonPrimitive?.content.orEmpty()

        L.info("Getting approves by date \'$fromDate\' - \'$toDate\'")
        val approvesByDate = if (configuration[Index.PROJECT] == Type.STRING) {
            val projectId = projectPrimitive.content
            useCaseFactory.getMergedMergeRequests(projectId, fromDate, toDate)
        } else {
            val projectId = projectPrimitive.long
            useCaseFactory.getMergedMergeRequests(projectId, fromDate, toDate)
        }

        val allUsers = approvesByDate.values.flatMapTo(mutableSetOf()) { it.keys }

        L.info("Getting info for ${allUsers.size} reviewers")
        val reviewersInfo = if (configuration[Index.PROJECT] == Type.STRING) {
            useCaseFactory.getReviewersInfo(
                projectPrimitive.content,
                *allUsers.map { it.id }.toLongArray()
            )
        } else {
            useCaseFactory.getReviewersInfo(
                projectPrimitive.long,
                *allUsers.map { it.id }.toLongArray()
            )
        }

        val writeReviewersToFile = useCaseFactory.writeReviewersToFile
        L.info("Preparing approves by date info for ${allUsers.size} reviewers")
        val approves = mutableListOf<Pair<LocalDate, Map<User, GetReviewersInfo.ReviewerInfo>>>()
        approves.add(LocalDate.now() to reviewersInfo.associateBy { it.user })
        approvesByDate.entries
            .reversed()
            .forEach { (date, userToApprove) ->
                val (lastDate, lastUsers) = approves.last()
                val localDate = LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE)
                if (lastDate == localDate) return@forEach

                L.info("counting for \'$date\'...")
                val newUsers = lastUsers.mapValues { (user, info) ->
                    userToApprove[user]?.let { count ->
                        info.copy(approved = info.approved - count)
                    } ?: info
                }
                approves.add(localDate to newUsers)
            }
        approves.forEach { (date, users) ->
            output?.let {
                writeReviewersToFile(it, users.values, date)
            } ?: run {
                users.values.forEachIndexed { index, (approved, user) ->
                    L.info("${index + 1},$approved,${user.username},${user.name}")
                }
            }
        }
        L.info("${name ?: this.name} done!")
        return

        val extraUsers = if (configuration[Index.PROJECT] == Type.STRING) {
            val projectId = projectPrimitive.content
            useCaseFactory.getMergedMergeRequests.invoke(projectId, fromDate, toDate)
            when (configuration[Index.USERS]) {
                Type.ARRAY_OF_STRING -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireStringArray())
                Type.ARRAY_OF_LONG -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireLongArray())
                Type.STRING -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.content)
                Type.LONG -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.long)
                Type.EMPTY -> emptyList()
            }
        } else {
            val projectId = projectPrimitive.long
            useCaseFactory.getMergedMergeRequests.invoke(projectId, fromDate, toDate)
            return
            when (configuration[Index.USERS]) {
                Type.ARRAY_OF_STRING -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireStringArray())
                Type.ARRAY_OF_LONG -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireLongArray())
                Type.STRING -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.content)
                Type.LONG -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.long)
                Type.EMPTY -> emptyList()
            }
        }

        val reviewersInfoByGroup = if (extraUsers.isEmpty() || configuration[Index.GROUP] != Type.EMPTY) {
            when {
                Type.STRING and Type.EMPTY -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.content)
                }

                Type.STRING and Type.LONG -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.content, groupPrimitive!!.long)
                }

                Type.STRING and Type.ARRAY_OF_STRING -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.content, *groupArray.requireStringArray())
                }

                Type.STRING and Type.ARRAY_OF_LONG -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.content, *groupArray.requireLongArray())
                }

                Type.LONG and Type.EMPTY -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.long)
                }

                Type.LONG and Type.ARRAY_OF_STRING -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.long, *groupArray.requireStringArray())
                }

                Type.LONG and Type.ARRAY_OF_LONG -> {
                    useCaseFactory.getReviewersInfoByGroup(projectPrimitive!!.long, *groupArray.requireLongArray())
                }

                else -> {
                    throw IllegalStateException(
                        "Unknown configuration: ${
                            Index.values().map { "${it.name}:${configuration[it]}" }.joinToString()
                        }"
                    )
                }
            }
        } else {
            emptyList()
        }

        val mergedReviewers = if (extraUsers.isNotEmpty()) {
            reviewersInfoByGroup.toSortedSet(GetReviewersInfo.reviewerInfoComparator).apply { addAll(extraUsers) }
        } else {
            reviewersInfoByGroup
        }
//        val writeReviewersToFile = useCaseFactory.writeReviewersToFile
//        output?.let {
//            writeReviewersToFile(it, mergedReviewers)
//        } ?: run {
//            mergedReviewers.forEachIndexed { index, (approved, user) ->
//                L.info("${index + 1},$approved,${user.username},${user.name}")
//            }
//        }
        L.info("${name ?: this.name} done!")
    }

    private fun configurationToString(): String =
        Index.values().map { "${it.name}:${configuration[it]}" }.joinToString()

    private infix fun Type.and(groupType: Type): Boolean {
        return configuration[Index.PROJECT] == this && configuration[Index.GROUP] == groupType
    }

    private fun List<JsonPrimitive>?.requireStringList() = this!!.map { it.content }
    private fun List<JsonPrimitive>?.requireLongList() = this!!.map { it.long }

    private fun List<JsonPrimitive>?.requireStringArray() = requireStringList().toTypedArray()
    private fun List<JsonPrimitive>?.requireLongArray() = requireLongList().toLongArray()

    private fun JsonElement?.array(index: Index): List<JsonPrimitive>? = (this as? JsonArray)
        ?.takeIf { it.isNotEmpty() }
        ?.map { it.jsonPrimitive }
        ?.also { configuration[index] = if (it.first().isString) Type.ARRAY_OF_STRING else Type.ARRAY_OF_LONG }

    private fun JsonElement?.primitive(index: Index): JsonPrimitive? = (this as? JsonPrimitive)?.also {
        configuration[index] = if (it.isString) Type.STRING else Type.LONG
    }

    private operator fun Array<Type>.set(idx: Index, value: Type) = set(idx.ordinal, value)
    private operator fun Array<Type>.get(idx: Index) = get(idx.ordinal)
    enum class Type {
        EMPTY, LONG, STRING, ARRAY_OF_LONG, ARRAY_OF_STRING
    }

    private enum class Index {
        GROUP, PROJECT, USERS
    }
}