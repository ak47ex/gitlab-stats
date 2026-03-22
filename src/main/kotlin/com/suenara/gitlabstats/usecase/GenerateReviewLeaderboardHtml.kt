package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.Badge
import com.suenara.gitlabstats.model.BadgeWithLevel
import com.suenara.gitlabstats.model.ReviewLeaderboardEntry
import com.suenara.gitlabstats.model.ReviewLeaderboardResult
import com.suenara.gitlabstats.model.User
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * Generates an interactive HTML5 leaderboard page for review statistics.
 * Russian localization.
 */
class GenerateReviewLeaderboardHtml {

    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    suspend operator fun invoke(
        fileName: String,
        result: ReviewLeaderboardResult,
        title: String = "Лидерборд ревью"
    ) {
        val html = generateHtml(title, result)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(title: String, result: ReviewLeaderboardResult): String {
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")
        val quantumFormatter = DateTimeFormatter.ofPattern("dd MMM")

        val topEntry = result.entries.firstOrNull()
        val avgTimeDisplay = result.entries
            .mapNotNull { it.avgTimeToFirstComment }
            .takeIf { it.isNotEmpty() }
            ?.let { Duration.ofMillis(it.map { d -> d.toMillis() }.average().toLong()) }
            ?.let { formatDuration(it) } ?: "н/д"

        // Quantum period stats
        val quantumTopEntry = result.quantumEntries.firstOrNull()
        val quantumAvgTimeDisplay = result.quantumEntries
            .mapNotNull { it.avgTimeToFirstComment }
            .takeIf { it.isNotEmpty() }
            ?.let { Duration.ofMillis(it.map { d -> d.toMillis() }.average().toLong()) }
            ?.let { formatDuration(it) } ?: "н/д"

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
            background: linear-gradient(135deg, #0f0f23 0%, #1a1a3e 100%);
            color: #e0e0e0;
            min-height: 100vh;
            padding: 20px;
        }
        .header {
            text-align: center;
            margin-bottom: 30px;
        }
        h1 {
            font-size: 32px;
            margin-bottom: 8px;
            background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
        }
        .subtitle {
            color: #888;
            font-size: 14px;
        }
        .period-info {
            display: flex;
            justify-content: center;
            gap: 30px;
            margin-top: 15px;
            flex-wrap: wrap;
        }
        .period-badge {
            background: rgba(255,255,255,0.1);
            padding: 6px 16px;
            border-radius: 20px;
            font-size: 13px;
        }
        .period-badge strong { color: #4fc3f7; }

        /* Summary Section */
        .summary-section {
            max-width: 1200px;
            margin: 0 auto 30px;
        }
        .summary-grid {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
            gap: 15px;
        }
        .summary-card {
            background: rgba(255,255,255,0.05);
            border-radius: 12px;
            padding: 20px;
            text-align: center;
            border: 1px solid rgba(255,255,255,0.1);
        }
        .summary-card.highlight {
            background: linear-gradient(135deg, rgba(255, 215, 0, 0.15) 0%, rgba(255, 140, 0, 0.15) 100%);
            border-color: rgba(255, 215, 0, 0.3);
        }
        .summary-value {
            font-size: 28px;
            font-weight: bold;
            color: #ffd700;
        }
        .summary-label {
            font-size: 12px;
            color: #888;
            margin-top: 4px;
        }

        /* Tabs */
        .tabs-container {
            max-width: 1200px;
            margin: 0 auto 20px;
        }
        .tabs {
            display: flex;
            gap: 10px;
            justify-content: center;
            margin-bottom: 20px;
        }
        .tab {
            padding: 10px 24px;
            background: rgba(255,255,255,0.05);
            border: 1px solid rgba(255,255,255,0.1);
            border-radius: 25px;
            cursor: pointer;
            font-size: 14px;
            transition: all 0.2s;
        }
        .tab:hover { background: rgba(255,255,255,0.1); }
        .tab.active {
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            color: #fff;
            border-color: transparent;
        }

        /* Leaderboard */
        .leaderboard-container {
            max-width: 1200px;
            margin: 0 auto;
            overflow-x: auto;
        }
        .leaderboard-table {
            width: 100%;
            border-collapse: collapse;
            background: rgba(255,255,255,0.03);
            border-radius: 16px;
            overflow: hidden;
            min-width: 900px;
        }
        .leaderboard-table th {
            background: rgba(255,255,255,0.05);
            padding: 15px 12px;
            text-align: left;
            font-size: 11px;
            text-transform: uppercase;
            color: #888;
            border-bottom: 1px solid rgba(255,255,255,0.1);
        }
        .leaderboard-table td {
            padding: 15px 12px;
            border-bottom: 1px solid rgba(255,255,255,0.05);
            vertical-align: middle;
        }
        .leaderboard-table tr:hover {
            background: rgba(255,255,255,0.03);
        }
        .leaderboard-table tr.top-3 {
            background: rgba(255, 215, 0, 0.05);
        }
        .leaderboard-table tr.top-1 {
            background: linear-gradient(90deg, rgba(255, 215, 0, 0.1) 0%, transparent 100%);
        }

        /* Position */
        .position {
            width: 36px;
            height: 36px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-weight: bold;
            font-size: 14px;
        }
        .position.gold { background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%); color: #000; }
        .position.silver { background: linear-gradient(135deg, #c0c0c0 0%, #a0a0a0 100%); color: #000; }
        .position.bronze { background: linear-gradient(135deg, #cd7f32 0%, #a0522d 100%); color: #fff; }
        .position.normal { background: rgba(255,255,255,0.1); color: #888; }

        /* User info */
        .user-cell {
            display: flex;
            align-items: center;
            gap: 12px;
        }
        .user-avatar {
            width: 40px;
            height: 40px;
            border-radius: 50%;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 14px;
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
        .user-name {
            font-weight: 500;
            color: #fff;
        }
        .user-username {
            font-size: 12px;
            color: #888;
        }

        /* Score */
        .score-cell {
            font-size: 18px;
            font-weight: bold;
            color: #4fc3f7;
        }

        /* Metrics */
        .metric-cell {
            text-align: center;
        }
        .metric-value {
            font-size: 14px;
            font-weight: 600;
            color: #e0e0e0;
        }
        .metric-bar {
            height: 4px;
            background: rgba(255,255,255,0.1);
            border-radius: 2px;
            margin-top: 4px;
            overflow: hidden;
        }
        .metric-bar-fill {
            height: 100%;
            background: linear-gradient(90deg, #4fc3f7 0%, #7c4dff 100%);
            border-radius: 2px;
            transition: width 0.3s;
        }

        /* Badges */
        .badges-cell {
            display: flex;
            flex-wrap: wrap;
            gap: 4px;
            max-width: 250px;
        }
        .badge {
            display: inline-flex;
            align-items: center;
            gap: 4px;
            padding: 4px 8px;
            background: rgba(255,255,255,0.1);
            border-radius: 12px;
            font-size: 11px;
            cursor: help;
            white-space: nowrap;
        }
        .badge.level-1 { background: rgba(205, 127, 50, 0.3); border: 1px solid #cd7f32; }
        .badge.level-2 { background: rgba(192, 192, 192, 0.3); border: 1px solid #c0c0c0; }
        .badge.level-3 { background: rgba(255, 215, 0, 0.2); border: 1px solid #ffd700; }
        .badge.level-4 { background: rgba(79, 195, 247, 0.2); border: 1px solid #4fc3f7; }
        .badge.level-5 { background: rgba(124, 77, 255, 0.3); border: 1px solid #7c4dff; }
        .badge-icon { font-size: 14px; }
        .badge-level { font-size: 9px; opacity: 0.7; }
        .badge.easter-egg {
            animation: rainbow 3s linear infinite;
        }
        @keyframes rainbow {
            0% { border-color: #ff6b6b; }
            16% { border-color: #ffd700; }
            33% { border-color: #4caf50; }
            50% { border-color: #4fc3f7; }
            66% { border-color: #7c4dff; }
            83% { border-color: #e040fb; }
            100% { border-color: #ff6b6b; }
        }

        /* Streak */
        .streak-cell { text-align: center; }
        .streak-value {
            font-size: 16px;
            font-weight: bold;
        }
        .streak-value.hot { color: #ff6b6b; }
        .streak-value.warm { color: #ffa726; }
        .streak-value.cool { color: #4fc3f7; }

        /* Time */
        .time-cell {
            font-size: 13px;
            color: #888;
        }

        /* Recommendations */
        .recommendations-section {
            margin-top: 40px;
            max-width: 1200px;
            margin-left: auto;
            margin-right: auto;
        }
        .recommendation-card {
            background: rgba(255,255,255,0.03);
            border-radius: 12px;
            padding: 15px 20px;
            margin-bottom: 10px;
            border-left: 3px solid #ff8c00;
        }
        .recommendation-card.positive { border-color: #4caf50; }
        .recommendation-title {
            font-weight: 500;
            margin-bottom: 5px;
        }
        .recommendation-detail {
            font-size: 13px;
            color: #888;
        }

        /* Tooltip */
        .tooltip {
            position: fixed;
            background: #333;
            color: #fff;
            padding: 8px 12px;
            border-radius: 6px;
            font-size: 12px;
            z-index: 1000;
            pointer-events: none;
            max-width: 300px;
            line-height: 1.4;
        }
        .tooltip .easter-egg-hint {
            color: #ffd700;
            font-style: italic;
            margin-top: 4px;
            font-size: 11px;
        }
    </style>
</head>
<body>
    <div class="header">
        <h1>$title</h1>
        <p class="subtitle" id="subtitle">${displayFormatter.format(result.periodStart)} — ${displayFormatter.format(result.periodEnd)}</p>
        <div class="period-info" id="period-info">
            <div class="period-badge"><strong id="mr-count">${result.totalMrCount}</strong> Merge Requests</div>
            <div class="period-badge"><strong id="author-count">${result.totalAuthorCount}</strong> авторов</div>
            <div class="period-badge"><strong id="reviewer-count">${result.entries.size}</strong> ревьюверов</div>
            ${if (result.quantumStart != null) """<div class="period-badge">Текущий период: <strong>${quantumFormatter.format(result.quantumStart)} — ${quantumFormatter.format(result.quantumEnd!!)}</strong></div>""" else ""}
        </div>
    </div>

    <div class="summary-section" id="summary-section">
        ${generateSummarySection(result, topEntry, avgTimeDisplay)}
    </div>

    ${if (result.quantumEntries.isNotEmpty()) """
    <div class="tabs-container">
        <div class="tabs">
            <div class="tab active" onclick="showTab('full')">Весь период</div>
            <div class="tab" onclick="showTab('quantum')">Текущий ${result.quantumStart?.let { quantumFormatter.format(it) }} — ${result.quantumEnd?.let { quantumFormatter.format(it) }}</div>
        </div>
    </div>
    """ else ""}

    <div id="full-period" class="leaderboard-container">
        <table class="leaderboard-table">
            <thead>
                <tr>
                    <th>#</th>
                    <th>Ревьювер</th>
                    <th>Score</th>
                    <th style="text-align:center;">Аппрувы</th>
                    <th style="text-align:center;">Треды</th>
                    <th style="text-align:center;">Комменты</th>
                    <th style="text-align:center;">MR Coverage</th>
                    <th style="text-align:center;">Diversity</th>
                    <th style="text-align:center;">Качество</th>
                    <th style="text-align:center;">Streak</th>
                    <th style="text-align:center;">Время</th>
                    <th>Достижения</th>
                </tr>
            </thead>
            <tbody>
                ${result.entries.mapIndexed { index, entry ->
                    generateLeaderboardRow(entry, index, result.entries.map { it.engagementScore }.maxOrNull() ?: 1.0)
                }.joinToString("\n")}
            </tbody>
        </table>
    </div>

    ${if (result.quantumEntries.isNotEmpty()) """
    <div id="quantum-period" class="leaderboard-container" style="display:none;">
        <table class="leaderboard-table">
            <thead>
                <tr>
                    <th>#</th>
                    <th>Ревьювер</th>
                    <th>Score</th>
                    <th style="text-align:center;">Аппрувы</th>
                    <th style="text-align:center;">Треды</th>
                    <th style="text-align:center;">Комменты</th>
                    <th style="text-align:center;">MR Coverage</th>
                    <th style="text-align:center;">Diversity</th>
                    <th style="text-align:center;">Качество</th>
                    <th style="text-align:center;">Streak</th>
                    <th style="text-align:center;">Время</th>
                    <th>Достижения</th>
                </tr>
            </thead>
            <tbody>
                ${result.quantumEntries.mapIndexed { index, entry ->
                    generateLeaderboardRow(entry, index, result.quantumEntries.map { it.engagementScore }.maxOrNull() ?: 1.0)
                }.joinToString("\n")}
            </tbody>
        </table>
    </div>
    """ else ""}

    <div class="recommendations-section" id="recommendations">
        <h3 style="font-size: 18px; margin-bottom: 15px; color: #4fc3f7;">Рекомендации</h3>
        ${generateRecommendations(result)}
    </div>

    <script>
        const fullPeriodData = {
            subtitle: "${displayFormatter.format(result.periodStart)} — ${displayFormatter.format(result.periodEnd)}",
            mrCount: ${result.totalMrCount},
            authorCount: ${result.totalAuthorCount},
            reviewerCount: ${result.entries.size},
            summary: `${generateSummarySection(result, topEntry, avgTimeDisplay)}`,
            recommendations: `${generateRecommendations(result)}`
        };

        const quantumPeriodData = ${if (result.quantumEntries.isNotEmpty()) """{
            subtitle: "${result.quantumStart?.let { displayFormatter.format(it) }} — ${result.quantumEnd?.let { displayFormatter.format(it) }}",
            mrCount: ${result.quantumMrCount},
            authorCount: ${result.quantumAuthorCount},
            reviewerCount: ${result.quantumEntries.size},
            summary: `${generateSummarySectionQuantum(result, quantumTopEntry, quantumAvgTimeDisplay)}`,
            recommendations: `${generateRecommendationsQuantum(result)}`
        }""" else "null"};

        function showTab(tab) {
            document.querySelectorAll('.tab').forEach(t => t.classList.remove('active'));
            event.target.classList.add('active');

            document.getElementById('full-period').style.display = tab === 'full' ? 'block' : 'none';
            document.getElementById('quantum-period').style.display = tab === 'quantum' ? 'block' : 'none';

            // Update header and summary based on selected tab
            const data = tab === 'full' ? fullPeriodData : quantumPeriodData;
            if (data) {
                document.getElementById('subtitle').textContent = data.subtitle;
                document.getElementById('mr-count').textContent = data.mrCount;
                document.getElementById('author-count').textContent = data.authorCount;
                document.getElementById('reviewer-count').textContent = data.reviewerCount;
                document.getElementById('summary-section').innerHTML = data.summary;
                document.getElementById('recommendations').innerHTML = '<h3 style="font-size: 18px; margin-bottom: 15px; color: #4fc3f7;">Рекомендации</h3>' + data.recommendations;
            }
        }

        // Tooltip handling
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

    private fun generateSummarySection(result: ReviewLeaderboardResult, topEntry: ReviewLeaderboardEntry?, avgTimeDisplay: String): String {
        return """
        <div class="summary-grid">
            <div class="summary-card highlight">
                <div class="summary-value">${topEntry?.engagementScore?.toInt() ?: 0}</div>
                <div class="summary-label">Лидер по вовлечённости</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f", result.teamStats.avgEngagementScore)}</div>
                <div class="summary-label">Средний Engagement Score</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f%%", result.teamStats.avgMrCoverage)}</div>
                <div class="summary-label">Средний MR Coverage</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f%%", result.teamStats.avgAuthorDiversity)}</div>
                <div class="summary-label">Средняя Author Diversity</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">$avgTimeDisplay</div>
                <div class="summary-label">Среднее время до первого коммента</div>
            </div>
        </div>
    """
    }

    private fun generateSummarySectionQuantum(result: ReviewLeaderboardResult, topEntry: ReviewLeaderboardEntry?, avgTimeDisplay: String): String {
        val avgEngagement = result.quantumEntries.takeIf { it.isNotEmpty() }?.map { it.engagementScore }?.average() ?: 0.0
        val avgCoverage = result.quantumEntries.takeIf { it.isNotEmpty() }?.map { it.mrCoverage }?.average() ?: 0.0
        val avgDiversity = result.quantumEntries.takeIf { it.isNotEmpty() }?.map { it.authorDiversity }?.average() ?: 0.0

        return """
        <div class="summary-grid">
            <div class="summary-card highlight">
                <div class="summary-value">${topEntry?.engagementScore?.toInt() ?: 0}</div>
                <div class="summary-label">Лидер за период</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f", avgEngagement)}</div>
                <div class="summary-label">Средний Engagement Score</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f%%", avgCoverage)}</div>
                <div class="summary-label">Средний MR Coverage</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">${String.format(Locale.US, "%.1f%%", avgDiversity)}</div>
                <div class="summary-label">Средняя Author Diversity</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">$avgTimeDisplay</div>
                <div class="summary-label">Среднее время до первого коммента</div>
            </div>
        </div>
    """
    }

    private fun generateLeaderboardRow(
        entry: ReviewLeaderboardEntry,
        index: Int,
        maxScore: Double
    ): String {
        val positionClass = when (index) {
            0 -> "gold"
            1 -> "silver"
            2 -> "bronze"
            else -> "normal"
        }
        val rowClass = when (index) {
            0 -> "top-1"
            1, 2 -> "top-3"
            else -> ""
        }

        val initials = entry.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        val avatarHtml = generateAvatarHtml(entry.user.avatarUrl, initials)

        val coverageBarWidth = entry.mrCoverage.coerceIn(0.0, 100.0)
        val diversityBarWidth = entry.authorDiversity.coerceIn(0.0, 100.0)

        val streakClass = when {
            entry.streak >= 10 -> "hot"
            entry.streak >= 5 -> "warm"
            else -> "cool"
        }

        val timeDisplay = entry.avgTimeToFirstComment?.let { formatDuration(it) } ?: "н/д"
        val qualityDisplay = if (entry.reviewQuality > 0) String.format(Locale.US, "%.1f", entry.reviewQuality) else "н/д"

        return """
        <tr class="$rowClass">
            <td><div class="position $positionClass">${index + 1}</div></td>
            <td>
                <div class="user-cell">
                    <div class="user-avatar">$avatarHtml</div>
                    <div>
                        <div class="user-name">${escapeHtml(entry.user.name)}</div>
                        <div class="user-username">@${escapeHtml(entry.user.username)}</div>
                    </div>
                </div>
            </td>
            <td>
                <div class="score-cell" data-tooltip="Engagement Score\nАппрувы×1 + Треды×3 + Комменты×1">${String.format(Locale.US, "%.0f", entry.engagementScore)}</div>
            </td>
            <td class="metric-cell">
                <div class="metric-value">${entry.stats.approves}</div>
            </td>
            <td class="metric-cell">
                <div class="metric-value">${entry.stats.threads}</div>
            </td>
            <td class="metric-cell">
                <div class="metric-value">${entry.stats.comments}</div>
            </td>
            <td class="metric-cell">
                <div class="metric-value" data-tooltip="MR Coverage\n${entry.stats.mrIdsWithActivity.size} из MRs">${String.format(Locale.US, "%.0f%%", entry.mrCoverage)}</div>
                <div class="metric-bar"><div class="metric-bar-fill" style="width: ${coverageBarWidth}%"></div></div>
            </td>
            <td class="metric-cell">
                <div class="metric-value" data-tooltip="Author Diversity\n${entry.stats.authorIdsReviewed.size} уникальных авторов">${String.format(Locale.US, "%.0f%%", entry.authorDiversity)}</div>
                <div class="metric-bar"><div class="metric-bar-fill" style="width: ${diversityBarWidth}%"></div></div>
            </td>
            <td class="metric-cell">
                <div class="metric-value" data-tooltip="Review Quality\nТредов на аппрув">$qualityDisplay</div>
            </td>
            <td class="streak-cell">
                <div class="streak-value $streakClass" data-tooltip="Текущая серия: ${entry.streak} дней\nМаксимальная: ${entry.maxStreak} дней">${entry.streak}🔥</div>
            </td>
            <td class="time-cell">$timeDisplay</td>
            <td>
                <div class="badges-cell">
                    ${entry.badges.map { badge ->
                        val levelClass = "level-${badge.level.level}"
                        val easterEggClass = if (badge.badge.easterEgg != null) "easter-egg" else ""
                        val tooltip = if (badge.badge.easterEgg != null) {
                            "${badge.badge.displayName}\n${badge.badge.description}: ${String.format(Locale.US, "%.1f", badge.value)}\nУровень: ${badge.level.title}\n\n💬 ${badge.badge.easterEgg}"
                        } else {
                            "${badge.badge.displayName}\n${badge.badge.description}: ${String.format(Locale.US, "%.1f", badge.value)}\nУровень: ${badge.level.title}"
                        }
                        """<div class="badge $levelClass $easterEggClass" data-tooltip="$tooltip"><span class="badge-icon">${badge.displayIcon}</span>${badge.badge.displayName}<span class="badge-level">L${badge.level.level}</span></div>"""
                    }.joinToString("\n")}
                </div>
            </td>
        </tr>
    """.trimIndent()
    }

    private fun generateRecommendations(result: ReviewLeaderboardResult): String {
        val recommendations = mutableListOf<String>()

        // Ревьюверы с высоким охватом (хвалить)
        val highCoverageReviewers = result.entries.filter { it.mrCoverage >= 50.0 && it.stats.approves > 0 }
        if (highCoverageReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🌟 Высокий охват MR</div>
                    <div class="recommendation-detail">
                        ${highCoverageReviewers.take(5).map { "${it.user.name} (${String.format("%.0f%%", it.mrCoverage)})" }.joinToString(", ")} покрывают большой процент MR.
                        Отличная работа по охвату кодовой базы!
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с высокой диверсификацией (хвалить)
        val highDiversityReviewers = result.entries.filter { it.authorDiversity >= 70.0 && it.stats.approves > 0 }
        if (highDiversityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🤝 Командные игроки</div>
                    <div class="recommendation-detail">
                        ${highDiversityReviewers.take(5).map { "${it.user.name} (${String.format("%.0f%%", it.authorDiversity)})" }.joinToString(", ")} ревьюят MR от широкого круга авторов.
                        Это способствует лучшему обмену знаниями в команде!
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с высоким качеством (потенциальные менторы)
        val highQualityReviewers = result.entries.filter { it.reviewQuality >= 3.0 && it.stats.approves > 0 }
        if (highQualityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🛡️ Стражи качества</div>
                    <div class="recommendation-detail">
                        ${highQualityReviewers.take(5).map { "${it.user.name} (${String.format("%.1f", it.reviewQuality)} тредов/аппрув)" }.joinToString(", ")} проводят глубокие ревью.
                        Стоит рассмотреть их как менторов для остальных!
                    </div>
                </div>
            """.trimIndent())
        }

        // Медленные ревьюверы
        val slowReviewers = result.entries.filter {
            it.avgTimeToFirstComment != null && it.avgTimeToFirstComment.toHours() > 24 && it.stats.approves > 0
        }
        if (slowReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card">
                    <div class="recommendation-title">⏰ Время реакции</div>
                    <div class="recommendation-detail">
                        ${slowReviewers.take(3).map { "${it.user.name} (${formatDuration(it.avgTimeToFirstComment!!)})" }.joinToString(", ")} имеют большое среднее время до первого коммента.
                        Возможно, стоит настроить уведомления или выделить слоты для ревью.
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с низкой диверсификацией (можно улучшить)
        val lowDiversityReviewers = result.entries
            .filter { it.authorDiversity < 40.0 && it.mrCoverage >= 20.0 && it.stats.approves > 0 }
            .sortedBy { it.authorDiversity }
        if (lowDiversityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card">
                    <div class="recommendation-title">💡 Диверсификация авторов</div>
                    <div class="recommendation-detail">
                        ${lowDiversityReviewers.take(3).map { "${it.user.name} (${String.format("%.0f%%", it.authorDiversity)})" }.joinToString(", ")} ревьюят MR ограниченного круга авторов.
                        Рассмотрите ротацию назначений ревью для лучшего покрытия команды.
                    </div>
                </div>
            """.trimIndent())
        }

        if (recommendations.isEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🎉 Отличная работа команды!</div>
                    <div class="recommendation-detail">
                        Команда поддерживает хорошие практики ревью по всем метрикам.
                        Продолжайте в том же духе!
                    </div>
                </div>
            """.trimIndent())
        }

        return recommendations.joinToString("\n")
    }

    private fun generateRecommendationsQuantum(result: ReviewLeaderboardResult): String {
        // Simplified recommendations for quantum period
        val topReviewers = result.quantumEntries.take(3)
        if (topReviewers.isEmpty()) {
            return """<div class="recommendation-card"><div class="recommendation-detail">Нет данных за текущий период</div></div>"""
        }

        return """
            <div class="recommendation-card positive">
                <div class="recommendation-title">🏆 Лидеры текущего периода</div>
                <div class="recommendation-detail">
                    ${topReviewers.mapIndexed { i, e -> "${i + 1}. ${e.user.name} (${String.format("%.0f", e.engagementScore)} очков)" }.joinToString("<br>")}
                </div>
            </div>
        """
    }

    private fun generateAvatarHtml(avatarUrl: String?, initials: String): String {
        if (avatarUrl.isNullOrBlank() || avatarUrl == "null") {
            return initials
        }

        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create(avatarUrl))
                .timeout(java.time.Duration.ofSeconds(5))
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

    private fun formatDuration(duration: Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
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
