package com.suenara.gitlabstats.llm

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.TeamAchievementsResult
import com.suenara.gitlabstats.model.UserQuestStatus
import com.suenara.gitlabstats.usecase.GetFullUserStats
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Generates reports using LLM.
 */
class LLMReportGenerator(
    private val client: LLMClient,
    private val promptBuilder: PromptBuilder = PromptBuilder()
) {

    /**
     * Generate a report for the specified type.
     */
    suspend fun generate(
        type: ReportType,
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>?,
        teamAchievements: TeamAchievementsResult?,
        dateRange: Pair<LocalDate, LocalDate>,
        additionalContext: Map<String, Any> = emptyMap()
    ): String {
        L.info("Generating $type report with ${client.providerName}...")

        val (systemPrompt, userPrompt) = promptBuilder.buildPrompt(
            type = type,
            stats = stats,
            questStatuses = questStatuses,
            teamAchievements = teamAchievements,
            dateRange = dateRange,
            additionalContext = additionalContext
        )

        val response = client.complete(userPrompt, systemPrompt)

        L.info("$type report generated successfully")
        return response
    }

    /**
     * Generate and save report to file.
     */
    suspend fun generateAndSave(
        type: ReportType,
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>?,
        teamAchievements: TeamAchievementsResult?,
        dateRange: Pair<LocalDate, LocalDate>,
        outputFileName: String,
        title: String = "LLM Report",
        additionalContext: Map<String, Any> = emptyMap()
    ): File {
        val content = generate(type, stats, questStatuses, teamAchievements, dateRange, additionalContext)

        val html = wrapInHtml(content, title, type, dateRange)
        val file = File("reports/$outputFileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)

        L.info("Report saved to: ${file.absolutePath}")
        return file
    }

    /**
     * Wrap markdown content in HTML template.
     */
    private fun wrapInHtml(
        content: String,
        title: String,
        type: ReportType,
        dateRange: Pair<LocalDate, LocalDate>
    ): String {
        val dateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy")
        val typeLabel = when (type) {
            ReportType.USER_FEEDBACK -> "Персональный фидбек"
            ReportType.WEEKLY_SUMMARY -> "Недельная сводка"
            ReportType.RETROSPECTIVE -> "Ретроспектива"
            ReportType.TEAM_HEALTH -> "Здоровье команды"
        }

        // Convert markdown-like content to HTML (simple conversion)
        val htmlContent = markdownToHtml(content)

        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>$title</title>
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
            background: linear-gradient(135deg, #1a1a2e 0%, #16213e 100%);
            color: #e0e0e0;
            min-height: 100vh;
            padding: 40px 20px;
            line-height: 1.6;
        }
        .container {
            max-width: 900px;
            margin: 0 auto;
            background: rgba(255, 255, 255, 0.05);
            border-radius: 16px;
            padding: 40px;
            border: 1px solid rgba(255, 255, 255, 0.1);
        }
        h1 { color: #4fc3f7; margin-bottom: 10px; font-size: 28px; }
        .meta {
            color: #888;
            margin-bottom: 30px;
            font-size: 14px;
        }
        .type-badge {
            display: inline-block;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            color: #fff;
            padding: 4px 12px;
            border-radius: 12px;
            font-size: 12px;
            margin-right: 10px;
        }
        .content {
            font-size: 16px;
        }
        .content h2 {
            color: #4fc3f7;
            margin: 30px 0 15px 0;
            padding-bottom: 8px;
            border-bottom: 1px solid rgba(255, 255, 255, 0.1);
        }
        .content h3 {
            color: #fff;
            margin: 20px 0 10px 0;
        }
        .content p {
            margin-bottom: 15px;
        }
        .content ul, .content ol {
            margin: 15px 0;
            padding-left: 25px;
        }
        .content li {
            margin-bottom: 8px;
        }
        .content strong {
            color: #fff;
        }
        .content code {
            background: rgba(0, 0, 0, 0.3);
            padding: 2px 6px;
            border-radius: 4px;
            font-family: 'Monaco', 'Consolas', monospace;
            font-size: 14px;
        }
        .content pre {
            background: rgba(0, 0, 0, 0.3);
            padding: 15px;
            border-radius: 8px;
            overflow-x: auto;
            margin: 15px 0;
        }
        .content blockquote {
            border-left: 3px solid #4fc3f7;
            padding-left: 15px;
            margin: 15px 0;
            color: #aaa;
        }
        .content table {
            border-collapse: collapse;
            width: 100%;
            margin: 15px 0;
        }
        .content th, .content td {
            border: 1px solid rgba(255,255,255,0.1);
            padding: 10px;
            text-align: left;
        }
        .content th {
            background: rgba(79, 195, 247, 0.1);
            color: #4fc3f7;
        }
        .content td {
            color: #e0e0e0;
        }
        .content input[type="checkbox"] {
            margin-right: 8px;
            transform: scale(1.2);
        }
        .content input[type="checkbox"]:checked {
            accent-color: #4fc3f7;
        }
        .footer {
            margin-top: 40px;
            padding-top: 20px;
            border-top: 1px solid rgba(255, 255, 255, 0.1);
            color: #666;
            font-size: 12px;
            text-align: center;
        }
        .llm-badge {
            display: inline-flex;
            align-items: center;
            gap: 6px;
            background: rgba(79, 195, 247, 0.1);
            padding: 6px 12px;
            border-radius: 20px;
            font-size: 11px;
            color: #4fc3f7;
            margin-top: 10px;
        }
    </style>
</head>
<body>
    <div class="container">
        <h1>$title</h1>
        <div class="meta">
            <span class="type-badge">$typeLabel</span>
            ${dateFormatter.format(dateRange.first)} — ${dateFormatter.format(dateRange.second)}
        </div>

        <div class="content">
            $htmlContent
        </div>

        <div class="footer">
            <div class="llm-badge">
                🤖 Generated with ${client.providerName}
            </div>
        </div>
    </div>
</body>
</html>
        """.trimIndent()
    }

    /**
     * Convert markdown to HTML with support for tables, checkboxes, and standard markdown.
     */
    private fun markdownToHtml(markdown: String): String {
        return markdown
            // Convert tables first (before other processing)
            .let { convertTables(it) }
            // Convert checkboxes
            .replace(Regex("\\[x\\]\\s*(.+)"), """<input type="checkbox" checked disabled> $1""")
            .replace(Regex("\\[ \\]\\s*(.+)"), """<input type="checkbox" disabled> $1""")
            // Headers
            .replace(Regex("^### (.+)$", RegexOption.MULTILINE), "<h3>$1</h3>")
            .replace(Regex("^## (.+)$", RegexOption.MULTILINE), "<h2>$1</h2>")
            .replace(Regex("^# (.+)$", RegexOption.MULTILINE), "<h1>$1</h1>")
            // Bold
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "<strong>$1</strong>")
            // Italic
            .replace(Regex("\\*(.+?)\\*"), "<em>$1</em>")
            // Code blocks
            .replace(Regex("```(.+?)```", RegexOption.DOT_MATCHES_ALL), "<pre><code>$1</code></pre>")
            // Inline code
            .replace(Regex("`(.+?)`"), "<code>$1</code>")
            // Lists
            .replace(Regex("^- (.+)$", RegexOption.MULTILINE), "<li>$1</li>")
            .replace(Regex("^(\\d+)\\. (.+)$", RegexOption.MULTILINE), "<li>$2</li>")
            // Blockquotes
            .replace(Regex("^> (.+)$", RegexOption.MULTILINE), "<blockquote>$1</blockquote>")
            // Paragraphs
            .split("\n\n").joinToString("") { para ->
                if (para.startsWith("<h") || para.startsWith("<li") || para.startsWith("<pre") ||
                    para.startsWith("<table") || para.startsWith("<blockquote")) {
                    para
                } else {
                    "<p>${para.replace("\n", "<br>")}</p>"
                }
            }
            // Wrap consecutive li elements in ul
            .replace(Regex("(<li>.*?</li>)(\\s*<li>.*?</li>)+")) { match ->
                "<ul>${match.value}</ul>"
            }
    }

    /**
     * Convert markdown tables to HTML tables.
     * Supports standard markdown table format with | separators.
     */
    private fun convertTables(text: String): String {
        val tablePattern = Regex(
            """((?:^\|.+\|\n)+)""",
            RegexOption.MULTILINE
        )

        return tablePattern.replace(text) { match ->
            val tableLines = match.value.trimEnd('\n').lines()
            if (tableLines.size < 2) return@replace match.value

            val sb = StringBuilder("<table>\n")
            var isHeader = true
            var separatorFound = false

            for (line in tableLines) {
                // Skip separator line (|---|---|...)
                if (line.contains(Regex("^\\|[-:\\s|]+\\|$"))) {
                    separatorFound = true
                    continue
                }

                // Parse cells
                val cells = line.trim('|').split('|').map { it.trim() }

                if (isHeader && !separatorFound) {
                    sb.append("<thead>\n<tr>\n")
                    cells.forEach { cell ->
                        sb.append("<th>$cell</th>\n")
                    }
                    sb.append("</tr>\n</thead>\n<tbody>\n")
                    isHeader = false
                } else {
                    sb.append("<tr>\n")
                    cells.forEach { cell ->
                        // Process cell content for inline formatting
                        val processedCell = cell
                            .replace(Regex("\\*\\*(.+?)\\*\\*"), "<strong>$1</strong>")
                            .replace(Regex("\\*(.+?)\\*"), "<em>$1</em>")
                            .replace(Regex("`(.+?)`"), "<code>$1</code>")
                        sb.append("<td>$processedCell</td>\n")
                    }
                    sb.append("</tr>\n")
                }
            }

            sb.append("</tbody>\n</table>\n")
            sb.toString()
        }
    }
}
