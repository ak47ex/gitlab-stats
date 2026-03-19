package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.MergeRequest
import com.suenara.gitlabstats.model.User
import java.io.BufferedWriter
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.toKotlinDuration

class WriteMergeRequestsToFile() {

    suspend operator fun invoke(fileName: String, reviewers: Map<User, List<MergeRequest>>) {
        val file = file(fileName)

        file.bufferedWriter().use { writer ->
            writer.write(reviewers)
        }
    }

    private fun BufferedWriter.write(reviewers: Map<User, List<MergeRequest>>) {
        append(HEAD)
        val now = LocalDateTime.now()
        reviewers.forEach { (user, mrs) ->
            if (mrs.isEmpty()) return@forEach

            appendLine("${user.name} has ${mrs.size} open merge requests:".h2)
            table {
                tableHead {
                    row {
                        cell { append("Title") }
                        cell { append("Created at") }
                        cell { append("Open duration") }
                        cell { append("In draft") }
                        cell { append("Merge status") }
                        cell { append("Detailed merge status") }
                        cell { append("Has conflicts") }
                        cell { append("Blocking discussions resolved") }
                        cell { append("GitLab link") }
                    }
                }

                tableBody {
                    mrs.forEach { mergeRequest ->
                        row {
                            with(mergeRequest) {
                                val created = parseDate(createdAt)
                                val duration = Duration.between(created, now)
                                cell { append(linkifyTask(title)) }
                                cell { append(printDate(created)) }
                                cell {
                                    val durationString = duration.toKotlinDuration()
                                        .toString()
                                        .let {
                                            if (duration.toDays() > DAYS_TO_HIGHLIGHT) {
                                                it.redBold
                                            } else {
                                                it
                                            }
                                        }
                                    append(durationString)
                                }
                                cell { append((draft || workInProgress).toString()) }
                                cell {
                                    val line = if (mergeStatus != MergeRequest.MergeStatus.CAN_BE_MERGED) {
                                        mergeStatus.toString().redBold
                                    } else if (blockingDiscussionsResolved == true) {
                                        mergeStatus.toString().green.bold
                                    } else {
                                        mergeStatus.toString()
                                    }
                                    append(line)
                                }
                                cell { append(detailedMergeStatus ?: "unknown") }
                                cell {
                                    val hasConf = hasConflicts ?: false
                                    val line = if (hasConf) {
                                        hasConf.toString().redBold
                                    } else {
                                        hasConf.toString()
                                    }
                                    append(line) }
                                cell {
                                    val resolved = blockingDiscussionsResolved ?: false
                                    val line = if (resolved) {
                                        resolved.toString()
                                    } else {
                                        resolved.toString().redBold
                                    }
                                    append(line)
                                }
                                cell { append("LINK".link(webUrl)) }
                            }
                        }
                    }
                }
            }
            newLine()
        }
        append(TAIL)
    }

    private fun file(filename: String) = File("merge_requests/$filename.html").apply {
        parentFile.mkdirs()
    }

    private val String.h1
        get() = "<h2>$this</h2>"

    private val String.h2
        get() = "<h2>$this</h2>"

    private val String.h3
        get() = "<h2>$this</h2>"

    private val String.bold
        get() = "<b>$this</b>"

    private val String.red
        get() = "<font color=\"#f00\">$this</font>"

    private val String.green
        get() = "<font color=\"#01a020\">$this</font>"

    private val String.redBold
        get() = red.bold

    private fun String.link(uri: String) = "<a href=\"$uri\">$this</a>"

    fun Appendable.table(block: Appendable.() -> Unit) {
        append("<table>")
        appendLine()
        block()
        appendLine()
        append("</table>")
    }

    fun Appendable.row(block: Appendable.() -> Unit) {
        append("<tr>")
        appendLine()
        block()
        appendLine()
        append("</tr>")
        appendLine()
    }

    fun Appendable.cell(block: Appendable.() -> Unit) {
        append("<td>")
        block()
        append("</td>")
        appendLine()
    }

    fun Appendable.tableHead(block: Appendable.() -> Unit) {
        append("<thead>")
        appendLine()
        block()
        append("</thead>")
        appendLine()
    }

    fun Appendable.tableBody(block: Appendable.() -> Unit) {
        append("<tbody>")
        appendLine()
        block()
        append("</tbody>")
    }

    private fun linkifyTask(string: String): String {
        val sb = StringBuilder(string)
        var startIndex = 0
        val matches = generateSequence(jiraTaskRegex.find(sb)) { jiraTaskRegex.find(sb, startIndex) }
        matches.forEach { matchResult ->
            val href = matchResult.value.link("https://jira.mvk.com/browse/${matchResult.value}")
            sb.replace(matchResult.range.first, matchResult.range.last + 1, href)
            startIndex = matchResult.range.first + href.length + 1
        }
        return sb.toString()
    }

    fun parseDate(dateString: String): LocalDateTime {
        return LocalDateTime.parse(dateString, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    fun printDate(date: LocalDateTime): String {
        return DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss").format(date)
    }

    companion object {

        private const val INDENT = "    "

        private val jiraTaskRegex = "[a-zA-Z]+-[\\d]+".toRegex()

        private val CSS = """
            |table, th, td {
            |  border: 1px solid;
            |}
        """.trimMargin()

        private val HEAD = """
            |<!DOCTYPE html>
            |<html lang="en">
            |<head>
            |    <meta charset="UTF-8">
            |    <title>Open merge requests</title>
            |    <style>
            |    $CSS
            |    </style>
            |</head>
            |<body>
        """.trimMargin()

        private val TAIL = """
            |</body>
            |</html>
        """.trimMargin()

        private const val DAYS_TO_HIGHLIGHT = 3
    }
}