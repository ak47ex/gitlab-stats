package com.suenara.gitlabstats.usecase

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * Generates an interactive HTML5 page with user statistics.
 * Features:
 * - Activity calendar (heatmap) with week days and dates
 * - Activity rose chart with 5 axes: MR, LOC, Comments, Approves, Lifetime
 * - Per-user detailed view with avatars
 * - Tooltips for all metrics
 */
class GenerateUserStatsHtml {

    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    suspend operator fun invoke(
        fileName: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        title: String = "GitLab Statistics",
        dateRange: Pair<LocalDate, LocalDate>? = null
    ) {
        val html = generateHtml(title, stats, dateRange)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(
        title: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        dateRange: Pair<LocalDate, LocalDate>?
    ): String {
        val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM")

        val (startDate, endDate) = dateRange ?: run {
            val allDates = stats.flatMap { it.dailyActivity.keys }
            (allDates.minOrNull() ?: LocalDate.now().minusMonths(1)) to (allDates.maxOrNull() ?: LocalDate.now())
        }

        val maxActivity = stats.maxOfOrNull { it.dailyActivity.values.maxOrNull() ?: 0 } ?: 1
        val maxScore = stats.maxOfOrNull { it.score }.takeIf { it != null && it > 0 } ?: 1L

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
            padding: 20px;
        }
        h1 { text-align: center; margin-bottom: 10px; color: #4fc3f7; }
        .subtitle { text-align: center; color: #888; margin-bottom: 30px; }
        .stats-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(480px, 1fr));
            gap: 20px;
            max-width: 2200px;
            margin: 0 auto;
        }
        .user-card {
            background: rgba(255,255,255,0.05);
            border-radius: 16px;
            padding: 20px;
            border: 1px solid rgba(255,255,255,0.1);
            transition: transform 0.2s, box-shadow 0.2s;
            position: relative;
            overflow: hidden;
        }
        .user-card:hover {
            transform: translateY(-4px);
            box-shadow: 0 10px 40px rgba(79, 195, 247, 0.2);
        }
        .user-header {
            display: flex;
            align-items: center;
            gap: 15px;
            margin-bottom: 15px;
        }
        .user-avatar {
            width: 50px;
            height: 50px;
            border-radius: 50%;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 18px;
            font-weight: bold;
            color: white;
            flex-shrink: 0;
            background-size: cover;
            background-position: center;
        }
        .user-avatar img {
            width: 100%;
            height: 100%;
            border-radius: 50%;
            object-fit: cover;
        }
        .user-info h3 { color: #fff; font-size: 18px; }
        .user-info .username { color: #888; font-size: 14px; }
        .score-badge {
            margin-left: auto;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            padding: 8px 16px;
            border-radius: 20px;
            font-weight: bold;
            font-size: 18px;
        }
        .metrics {
            display: grid;
            grid-template-columns: repeat(7, 1fr);
            gap: 6px;
            margin-bottom: 15px;
        }
        .metric {
            text-align: center;
            padding: 10px 4px;
            background: rgba(255,255,255,0.03);
            border-radius: 8px;
            cursor: help;
            position: relative;
        }
        .metric-value { font-size: 16px; font-weight: bold; color: #4fc3f7; }
        .metric-label { font-size: 9px; color: #888; margin-top: 4px; }
        .metric-unit { font-size: 10px; }
        .metric-label { font-size: 9px; color: #888; margin-top: 4px; }
        .metric {
            text-align: center;
            padding: 8px 4px;
            background: rgba(255,255,255,0.03);
            border-radius: 8px;
            cursor: help;
        }
        .metric-value { font-size: 16px; font-weight: bold; color: #4fc3f7; }
        .metric-label { font-size: 9px; color: #888; margin-top: 4px; }
        .calendar-container { margin-bottom: 15px; }
        .calendar-title { font-size: 12px; color: #888; margin-bottom: 8px; }
        .calendar-wrapper { display: flex; }
        .calendar-weekdays {
            display: flex;
            flex-direction: column;
            gap: 2px;
            margin-right: 4px;
        }
        .weekday-label {
            height: 14px;
            font-size: 9px;
            color: #666;
            display: flex;
            align-items: center;
            justify-content: flex-end;
            padding-right: 4px;
        }
        .calendar-main { flex: 1; overflow: hidden; }
        .calendar-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, 14px);
            grid-template-rows: repeat(7, 14px);
            grid-auto-flow: column;
            gap: 2px;
        }
        .calendar-day {
            width: 14px;
            height: 14px;
            border-radius: 3px;
            background: rgba(255,255,255,0.05);
            cursor: pointer;
        }
        .calendar-day.level-1 { background: rgba(79, 195, 247, 0.25); }
        .calendar-day.level-2 { background: rgba(79, 195, 247, 0.5); }
        .calendar-day.level-3 { background: rgba(79, 195, 247, 0.75); }
        .calendar-day.level-4 { background: #4fc3f7; }
        .rose-container {
            margin-top: 10px;
        }
        .rose-chart {
            width: 100%;
            height: 160px;
        }
        .legend {
            display: flex;
            flex-wrap: wrap;
            justify-content: center;
            gap: 8px;
            font-size: 10px;
            margin-top: 8px;
        }
        .legend-item {
            display: flex;
            align-items: center;
            gap: 4px;
            cursor: help;
        }
        .legend-color { width: 10px; height: 10px; border-radius: 2px; }
        .top-indicator {
            position: absolute;
            top: -8px;
            right: -8px;
            background: #ffd700;
            color: #000;
            width: 26px;
            height: 26px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 13px;
            font-weight: bold;
            z-index: 10;
        }
        .tooltip {
            position: fixed;
            background: #333;
            color: #fff;
            padding: 8px 12px;
            border-radius: 6px;
            font-size: 12px;
            z-index: 1000;
            pointer-events: none;
            max-width: 250px;
            line-height: 1.4;
        }
    </style>
</head>
<body>
    <h1>$title</h1>
    <p class="subtitle">${displayFormatter.format(startDate)} - ${displayFormatter.format(endDate)} • ${stats.size} developers</p>

    <div class="stats-grid">
        ${stats.mapIndexed { index, user ->
            generateUserCard(index + 1, user, startDate, endDate, maxActivity, maxScore, dateFormatter)
        }.joinToString("\n")}
    </div>

    <script>
        // Tooltip handling for all elements with data-tooltip
        document.addEventListener('mouseenter', e => {
            const target = e.target.closest('[data-tooltip]');
            if (!target) return;

            document.querySelectorAll('.tooltip').forEach(t => t.remove());
            const tooltip = document.createElement('div');
            tooltip.className = 'tooltip';
            tooltip.innerHTML = target.dataset.tooltip.replace(/\\n/g, '<br>');
            document.body.appendChild(tooltip);

            const rect = target.getBoundingClientRect();
            let left = rect.left;
            let top = rect.top - tooltip.offsetHeight - 8;

            // Adjust if tooltip goes off screen
            if (left + tooltip.offsetWidth > window.innerWidth) {
                left = window.innerWidth - tooltip.offsetWidth - 10;
            }
            if (top < 10) {
                top = rect.bottom + 8;
            }

            tooltip.style.left = left + 'px';
            tooltip.style.top = top + 'px';
        }, true);

        document.addEventListener('mouseleave', e => {
            if (e.target.closest('[data-tooltip]')) {
                document.querySelectorAll('.tooltip').forEach(t => t.remove());
            }
        }, true);
    </script>
</body>
</html>
""".trimIndent()
    }

    private fun generateUserCard(
        position: Int,
        stats: GetFullUserStats.UserFullStats,
        startDate: LocalDate,
        endDate: LocalDate,
        maxActivity: Int,
        maxScore: Long,
        dateFormatter: DateTimeFormatter
    ): String {
        val initials = stats.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        val avatarHtml = generateAvatarHtml(stats.user.avatarUrl, initials)

        // Format lifetime for display
        val lifetimeDisplay = formatLifetime(stats.avgMrLifetimeHours)
        val lifetimeTooltip = if (stats.avgMrLifetimeHours > 0) {
            "Average MR Lifetime\n${stats.avgMrLifetimeHours} hours\n${String.format(java.util.Locale.US, "%.2f", stats.avgMrLifetimeHours / 24.0)} days"
        } else {
            "Average MR Lifetime\nNo merged MRs in period"
        }

        return """
        <div class="user-card">
            ${if (position <= 3) """<div class="top-indicator">$position</div>""" else ""}
            <div class="user-header">
                <div class="user-avatar">$avatarHtml</div>
                <div class="user-info">
                    <h3>${escapeHtml(stats.user.name)}</h3>
                    <div class="username">@${escapeHtml(stats.user.username)}</div>
                </div>
                <div class="score-badge" data-tooltip="Score Calculation\nMerged: ${stats.mrMerged}\nComments: ${stats.comments}\nApproves: ${stats.approves}\nPenalty: ${calculatePenalty(stats.avgMrLifetimeHours)}">${stats.score}</div>
            </div>

            <div class="metrics">
                <div class="metric" data-tooltip="Opened MRs\nMerge requests created\nbut not yet merged">
                    <div class="metric-value">${stats.mrOpened}</div>
                    <div class="metric-label">Opened</div>
                </div>
                <div class="metric" data-tooltip="Merged MRs\nSuccessfully merged\ninto target branch">
                    <div class="metric-value">${stats.mrMerged}</div>
                    <div class="metric-label">Merged</div>
                </div>
                <div class="metric" data-tooltip="Closed MRs\nClosed without merging">
                    <div class="metric-value">${stats.mrClosed}</div>
                    <div class="metric-label">Closed</div>
                </div>
                <div class="metric" data-tooltip="Comments\nTotal comments posted\nin merge requests">
                    <div class="metric-value">${stats.comments}</div>
                    <div class="metric-label">Comments</div>
                </div>
                <div class="metric" data-tooltip="Approves\nApprovals given (counted only if\ncommented in MR or MR ≤50 LOC)">
                    <div class="metric-value">${stats.approves}</div>
                    <div class="metric-label">Approves</div>
                </div>
                <div class="metric" data-tooltip="Changed Lines of Code\nTotal lines added + removed\nacross all merged MRs">
                    <div class="metric-value">${stats.changedLoc}</div>
                    <div class="metric-label">LOC</div>
                </div>
                <div class="metric" data-tooltip="$lifetimeTooltip">
                    <div class="metric-value">${lifetimeDisplay}</div>
                    <div class="metric-label">Avg Life</div>
                </div>
            </div>

            <div class="calendar-container">
                <div class="calendar-title">Activity Calendar</div>
                ${generateCalendar(startDate, endDate, stats.dailyActivity, maxActivity, dateFormatter)}
            </div>

            <div class="rose-container">
                ${generateRoseChart(stats, maxScore)}
            </div>
        </div>
    """.trimIndent()
    }

    private fun calculatePenalty(avgMrLifetimeHours: Long): String {
        return if (avgMrLifetimeHours > 48) {
            val penalty = (avgMrLifetimeHours - 48) / 24
            "-$penalty (>${avgMrLifetimeHours}h lifetime)"
        } else {
            "0 (≤48h lifetime)"
        }
    }

    private fun formatLifetime(hours: Long): String {
        return if (hours <= 0) {
            "n/a"
        } else if (hours < 24) {
            "${hours}h"
        } else {
            val days = hours / 24
            val remainingHours = hours % 24
            if (remainingHours > 0) {
                "${days}d ${remainingHours}h"
            } else {
                "${days}d"
            }
        }
    }

    private fun generateAvatarHtml(avatarUrl: String?, initials: String): String {
        if (avatarUrl.isNullOrBlank() || avatarUrl == "null") {
            return initials
        }

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(avatarUrl))
                .timeout(java.time.Duration.ofSeconds(10))
                .GET()
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())

            if (response.statusCode() == 200 && response.body().isNotEmpty()) {
                val base64 = Base64.getEncoder().encodeToString(response.body())
                val mimeType = detectMimeType(response.body())
                """<img src="data:$mimeType;base64,$base64" alt="$initials" onerror="this.parentElement.innerText='$initials'"/>"""
            } else {
                initials
            }
        } catch (e: Exception) {
            initials
        }
    }

    private fun detectMimeType(data: ByteArray): String {
        return when {
            data.size >= 8 && data[0] == 0x89.toByte() && data[1] == 0x50.toByte() -> "image/png"
            data.size >= 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg"
            data.size >= 6 && data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte() -> "image/gif"
            data.size >= 4 && data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() -> "image/webp"
            else -> "image/png"
        }
    }

    private fun generateCalendar(
        startDate: LocalDate,
        endDate: LocalDate,
        activity: Map<LocalDate, Int>,
        maxActivity: Int,
        dateFormatter: DateTimeFormatter
    ): String {
        // Weekday labels (Mon=1, Sun=7 in ISO) - show Mon, Wed, Fri
        val weekdayLabels = (1..7).map { dayOfWeek ->
            val label = when (dayOfWeek) {
                1 -> "Пн"
                3 -> "Ср"
                5 -> "Пт"
                else -> ""
            }
            """<div class="weekday-label">$label</div>"""
        }.joinToString("\n")

        // Align to start of week (Monday = 1)
        var current = startDate
        while (current.dayOfWeek.value != 1) {
            current = current.minusDays(1)
        }
        val startAligned = current

        // Build calendar grid: rows are days of week, columns are weeks
        val days = mutableListOf<String>()
        var date = startAligned
        while (!date.isAfter(endDate)) {
            val count = activity[date] ?: 0
            val level = when {
                count == 0 -> ""
                count <= maxActivity * 0.25 -> "level-1"
                count <= maxActivity * 0.5 -> "level-2"
                count <= maxActivity * 0.75 -> "level-3"
                else -> "level-4"
            }
            val tooltip = if (count > 0) "${dateFormatter.format(date)}: $count activities" else ""
            val dataTooltip = if (count > 0) """data-tooltip="$tooltip"""" else ""
            days.add("""<div class="calendar-day $level" $dataTooltip></div>""")
            date = date.plusDays(1)
        }

        return """
            <div class="calendar-wrapper">
                <div class="calendar-weekdays">
                    $weekdayLabels
                </div>
                <div class="calendar-main">
                    <div class="calendar-grid">
                        ${days.joinToString("\n")}
                    </div>
                </div>
            </div>
        """.trimIndent()
    }

    private fun generateRoseChart(stats: GetFullUserStats.UserFullStats, maxScore: Long): String {
        if (stats.mrTotal == 0L && stats.comments == 0L && stats.approves == 0L) {
            return """<div style="text-align:center;color:#888;padding:40px;">No activity</div>"""
        }

        // Normalize values (0-100 scale)
        val maxLoc = 500L // reference for LOC scaling
        val maxLifetime = 168L // 1 week reference (hours), inverse

        val mrNorm = (stats.mrMerged.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        val locNorm = (stats.changedLoc.toFloat() / maxLoc * 100).coerceIn(0f, 100f)
        val commentsNorm = (stats.comments.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        val approvesNorm = (stats.approves.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        // Lifetime: shorter is better, so invert
        val lifetimeNorm = if (stats.avgMrLifetimeHours > 0) {
            ((maxLifetime - stats.avgMrLifetimeHours.coerceAtMost(maxLifetime)).toFloat() / maxLifetime * 100).coerceIn(0f, 100f)
        } else 50f // neutral if no data

        val values = listOf(mrNorm, locNorm, commentsNorm, approvesNorm, lifetimeNorm)
        val labels = listOf("MR", "LOC", "Comments", "Approves", "Speed")
        val colors = listOf("#4fc3f7", "#7c4dff", "#ff7043", "#66bb6a", "#ffd700")

        // Generate polygon points (5 axes at 72 degrees apart, starting from top)
        val points = values.mapIndexed { index, value ->
            val angle = -90 + index * 72 // Start from top, go clockwise
            val radius = value * 0.6f + 15 // Scale to fit (15-75 radius)
            polarToCartesian(angle, radius)
        }

        // Build path: M x1,y1 L x2,y2 L x3,y3 L x4,y4 L x5,y5 Z
        val pathPoints = points.map { (x, y) -> "$x,$y" }
        val pathData = "M${pathPoints[0]} L${pathPoints[1]} L${pathPoints[2]} L${pathPoints[3]} L${pathPoints[4]} Z"

        // Draw axes (5 lines from center)
        val axes = (0..4).map { i ->
            val angle = -90 + i * 72
            val end = polarToCartesian(angle, 80f)
            """<line x1="80" y1="80" x2="${end.first + 80}" y2="${end.second + 80}" stroke="rgba(255,255,255,0.1)" stroke-width="1"/>"""
        }.joinToString("\n")

        // Draw circles for scale
        val circles = listOf(25, 50, 75).map { r ->
            """<circle cx="80" cy="80" r="$r" fill="none" stroke="rgba(255,255,255,0.05)" stroke-width="1"/>"""
        }.joinToString("\n")

        // Labels at axis ends
        val labelsHtml = (0..4).map { i ->
            val angle = -90 + i * 72
            val pos = polarToCartesian(angle, 95f)
            val value = values[i].toInt()
            """<text x="${pos.first + 80}" y="${pos.second + 80}" text-anchor="middle" fill="${colors[i]}" font-size="10" font-weight="bold">${labels[i]}: $value</text>"""
        }.joinToString("\n")

        // Legend with tooltips
        val lifetimeDisplay = formatLifetime(stats.avgMrLifetimeHours)
        val legendTooltips = listOf(
            "Merged MRs: ${stats.mrMerged}\nSuccessfully merged requests",
            "Lines of Code: ${stats.changedLoc}\nTotal changed lines across MRs",
            "Comments: ${stats.comments}\nTotal comments posted",
            "Approves: ${stats.approves}\nApprovals (with conditions)",
            "Speed: $lifetimeDisplay\nAverage MR lifetime (${if (stats.avgMrLifetimeHours > 0) "${stats.avgMrLifetimeHours}h" else "no data"})"
        )

        return """
        <svg class="rose-chart" viewBox="0 0 160 160">
            $circles
            $axes
            <!-- Polygon -->
            <path d="$pathData" transform="translate(80,80)"
                  fill="rgba(79, 195, 247, 0.25)" stroke="#4fc3f7" stroke-width="2"/>
            <!-- Points -->
            ${points.mapIndexed { i, p ->
                """<circle cx="${p.first + 80}" cy="${p.second + 80}" r="4" fill="${colors[i]}"/>"""
            }.joinToString("\n")}
            $labelsHtml
        </svg>
        <div class="legend">
            <div class="legend-item" data-tooltip="${legendTooltips[0]}"><div class="legend-color" style="background:#4fc3f7"></div>MR (${stats.mrMerged})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[1]}"><div class="legend-color" style="background:#7c4dff"></div>LOC (${stats.changedLoc})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[2]}"><div class="legend-color" style="background:#ff7043"></div>Comments (${stats.comments})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[3]}"><div class="legend-color" style="background:#66bb6a"></div>Approves (${stats.approves})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[4]}"><div class="legend-color" style="background:#ffd700"></div>Speed ($lifetimeDisplay)</div>
        </div>
    """.trimIndent()
    }

    private fun polarToCartesian(angle: Int, radius: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angle.toDouble())
        val x = (radius * kotlin.math.cos(rad)).toFloat()
        val y = (radius * kotlin.math.sin(rad)).toFloat()
        return Pair(x.round(1), y.round(1))
    }

    private fun Float.round(decimals: Int): Float {
        var multiplier = 1.0f
        repeat(decimals) { multiplier *= 10 }
        return kotlin.math.round(this * multiplier) / multiplier
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
