package com.suenara.gitlabstats.action

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalQueries

/**
 *   {
 *     "name": "Collect IM summary",
 *     "action": "collect_summary_action",
 *     "suffix": "co-android-im",
 *     "input_dir": "archive",
 *     "output": "im-summary.csv"
 *   }
 */
class CollectSummaryAction : Action {

    override val name: String = "collect_summary_action"

    override suspend fun run(declaration: JsonObject) {
        val inputDirString = declaration.getStringOrEmpty("input_dir")
        val inputDir = File(inputDirString)
        if (!inputDir.canRead()) {
            throw IllegalArgumentException("Input directory $inputDirString is not available to read")
        }
        val inputFiles = collectFiles(inputDir, declaration.getStringOrEmpty("suffix"))
        val outputFile = createOutputFile(declaration.getStringOrEmpty("output"))

        val names = ArrayList<String>()

        val writer = StringBuilder()

        val latestEntry = mutableMapOf<String, Int>()

        inputFiles.forEach { file ->
            val entry = readFile(file)
            writer.append(entry.date)
            entry.entries.forEach {
                if (names.indexOf(it.username) < 0) {
                    names.add(it.username)
                }
            }
            names.forEach { name ->
                val totalReviewed = entry.entries.find { it.username == name }?.totalReviewed ?: latestEntry[name] ?: 0L
                writer.append(",${totalReviewed}")
            }
            writer.append(System.lineSeparator())
        }
        val header = names.joinToString(",", "date,", postfix = System.lineSeparator()) { it }
        writer.insert(0, header)

        outputFile.writeText(writer.toString())
    }

    private fun readFile(file: File): DateEntry {
        val entries = mutableListOf<Entry>()
        val date = file.readDate()
        var headerPassed = false
        file.bufferedReader().forEachLine { line ->
            if (!headerPassed) {
                headerPassed = true
                return@forEachLine
            }

            //position,position change,reviewed,reviewed change,username,name
            val columns = line.split(",")
            if (columns[4].trim() != "root") {
                entries.add(
                    Entry(
                        username = columns[4].trim(),
                        name = columns[5].trim(),
                        totalReviewed = columns[2].trim().toInt()
                    )
                )
            }
        }
        return DateEntry(date, entries)
    }

    private fun collectFiles(inputDir: File, suffix: String): List<File> {
        val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy")
        val filterBySuffix = suffix.isNotBlank()
        return inputDir.listFiles()
            ?.asSequence()
            .orEmpty()
            .flatMap { (if (it.isDirectory) collectFiles(it, suffix).asSequence() else sequenceOf(it)) }
            .filter { it.extension == "csv" }
            .let { sequence ->
                if (filterBySuffix) {
                    sequence.filter { it.nameWithoutExtension.endsWith(suffix) }
                } else {
                    sequence
                }
            }
            .toMutableList()
            .apply {
                sortBy {
                    dateFormatter.parse(it.readDate(), TemporalQueries.localDate())
                }
            }
    }

    private fun createOutputFile(path: String): File {
        return File(path).also { outputFile ->
            if (!outputFile.parentFile.exists() && !outputFile.parentFile.mkdirs()) {
                throw IllegalArgumentException("Output file couldn't be created: ${outputFile.parentFile} is not exists and restricted to create")
            }
            outputFile.createNewFile()
        }
    }

    private fun File.readDate(): String =
        nameWithoutExtension.substringBefore(' ', Files.getAttribute(this.toPath(), "creationTime").toString())

    private fun JsonObject.getStringOrEmpty(key: String): String = get(key).stringOrEmpty()

    private fun JsonElement?.stringOrEmpty(): String = this?.jsonPrimitive?.contentOrNull.orEmpty()

    private data class DateEntry(val date: String, val entries: List<Entry>)
    private data class Entry(val username: String, val name: String, val totalReviewed: Int)
}