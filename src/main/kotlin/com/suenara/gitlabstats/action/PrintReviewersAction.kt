package com.suenara.gitlabstats.action

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.UseCaseFactory
import com.suenara.gitlabstats.usecase.GetReviewersInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 *     "name": "My reviewers", //optional
 *     "action": "print_reviewers",
 *     "project": "project name" or 123,
 *     "group": ["group#2", "group#1"] or "group#1" or 5, //optional
 *     "users": ["v.vasin"] or "v.vasin" or 384, //optional
 *     "output": "some-prefix" //if empty — print in logs
 */
class PrintReviewersAction(private val useCaseFactory: UseCaseFactory) : Action {
    override val name: String = "print_reviewers"

    private val configuration = Array(Index.values().size) { Type.EMPTY }
    override suspend fun run(declaration: JsonObject) = PrintReviewersAction(useCaseFactory).internalRun(declaration)

    private suspend fun internalRun(declaration: JsonObject) {
        val name = declaration["name"]?.jsonPrimitive?.content
        L.info("Running ${name ?: this.name}")

        val project =
            requireNotNull(declaration["project"]) { "\"project\" is required for action. It could be id: Int or name: String" }
        val group = declaration["group"]
        val output = declaration["output"]?.jsonPrimitive?.content

        val projectArray = project.array(Index.PROJECT)
        val projectPrimitive = project.primitive(Index.PROJECT)

        val groupArray = group.array(Index.GROUP)
        val groupPrimitive = group.primitive(Index.GROUP)

        val users = declaration["users"]
        val usersArray = users.array(Index.USERS)
        val usersPrimitive = users.primitive(Index.USERS)
        val extraUsers = if (configuration[Index.PROJECT] == Type.STRING) {
            val projectId = projectPrimitive!!.content
            when (configuration[Index.USERS]) {
                Type.ARRAY_OF_STRING -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireStringArray())
                Type.ARRAY_OF_LONG -> useCaseFactory.getReviewersInfo(projectId, *usersArray.requireLongArray())
                Type.STRING -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.content)
                Type.LONG -> useCaseFactory.getReviewersInfo(projectId, usersPrimitive!!.long)
                Type.EMPTY -> emptyList()
            }
        } else {
            val projectId = projectPrimitive!!.long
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
        val writeReviewersToFile = useCaseFactory.writeReviewersToFile
        output?.let {
            writeReviewersToFile(it, mergedReviewers)
        } ?: run {
            mergedReviewers.forEachIndexed { index, (approved, user) ->
                L.info("${index + 1},$approved,${user.username},${user.name}")
            }
        }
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