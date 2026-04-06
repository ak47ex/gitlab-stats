package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.CrossTeamResult
import com.suenara.gitlabstats.model.TeamComparisonStats
import com.suenara.gitlabstats.model.TopPerformerByCategory
import com.suenara.gitlabstats.model.CrossTeamLeaderboardEntry
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * Generates HTML page for cross-team statistics report.
 */
class GenerateCrossTeamHtml {

    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

    operator fun invoke(
        fileName: String,
        result: CrossTeamResult,
        title: String = "Cross-Team Statistics"
    ) {
        val html = generateHtml(title, result)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(title: String, result: CrossTeamResult): String {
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

        .back-link {
            display: inline-flex;
            align-items: center;
            gap: 8px;
            color: #4fc3f7;
            text-decoration: none;
            margin-bottom: 20px;
            font-size: 14px;
        }
        .back-link:hover { text-decoration: underline; }

        .container { max-width: 1400px; margin: 0 auto; }

        .header {
            text-align: center;
            margin-bottom: 30px;
        }
        .header h1 {
            font-size: 32px;
            background: linear-gradient(135deg, #ba68c8 0%, #7c4dff 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
            margin-bottom: 10px;
        }
        .header .subtitle {
            color: #888;
            font-size: 14px;
        }

        .summary-section {
            max-width: 1400px;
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
            background: linear-gradient(135deg, rgba(186, 104, 200, 0.15) 0%, rgba(124, 77, 255, 0.15) 100%);
            border-color: rgba(186, 104, 200, 0.3);
        }
        .summary-value {
            font-size: 28px;
            font-weight: bold;
            color: #ba68c8;
        }
        .summary-label {
            font-size: 12px;
            color: #888;
            margin-top: 4px;
        }

        /* Section titles */
        .section-title {
            font-size: 20px;
            font-weight: 600;
            margin: 40px 0 20px;
            color: #fff;
            display: flex;
            align-items: center;
            gap: 10px;
        }

        /* Leaderboard Table */
        .leaderboard-container {
            overflow-x: auto;
            margin-bottom: 30px;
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
        }
        .leaderboard-table tr:hover {
            background: rgba(255,255,255,0.03);
        }
        .leaderboard-table tr.top-3 {
            background: rgba(186, 104, 200, 0.05);
        }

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
        .position.gold { background: linear-gradient(135deg, #ffd700, #ff8c00); color: #000; }
        .position.silver { background: linear-gradient(135deg, #c0c0c0, #a0a0a0); color: #000; }
        .position.bronze { background: linear-gradient(135deg, #cd7f32, #a0522d); color: #fff; }
        .position.normal { background: rgba(255,255,255,0.1); color: #888; }

        .user-cell {
            display: flex;
            align-items: center;
            gap: 12px;
        }
        .user-avatar {
            width: 40px;
            height: 40px;
            border-radius: 50%;
            background: linear-gradient(135deg, #ba68c8 0%, #7c4dff 100%);
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 14px;
            font-weight: bold;
            color: white;
        }
        .user-name { font-weight: 500; color: #fff; }
        .user-username { font-size: 12px; color: #888; }
        .team-badge {
            font-size: 11px;
            padding: 3px 8px;
            border-radius: 10px;
            background: rgba(79, 195, 247, 0.2);
            color: #4fc3f7;
        }

        .score-cell {
            font-size: 18px;
            font-weight: bold;
            color: #ba68c8;
        }
        .metric-cell { text-align: center; }
        .metric-value {
            font-size: 14px;
            font-weight: 600;
        }

        /* Team Comparison */
        .comparison-grid {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
            gap: 20px;
            margin-bottom: 30px;
        }
        .team-card {
            background: rgba(255,255,255,0.03);
            border-radius: 16px;
            padding: 24px;
            border: 1px solid rgba(255,255,255,0.1);
        }
        .team-card-header {
            display: flex;
            align-items: center;
            justify-content: space-between;
            margin-bottom: 20px;
        }
        .team-name {
            font-size: 18px;
            font-weight: 600;
            color: #fff;
        }
        .team-score {
            font-size: 24px;
            font-weight: bold;
            color: #ba68c8;
        }
        .team-stat {
            display: flex;
            justify-content: space-between;
            padding: 8px 0;
            border-bottom: 1px solid rgba(255,255,255,0.05);
            font-size: 13px;
        }
        .team-stat-label { color: #888; }
        .team-stat-value { color: #fff; font-weight: 500; }
        .team-top-performer {
            margin-top: 15px;
            padding-top: 15px;
            border-top: 1px solid rgba(255,255,255,0.1);
            font-size: 13px;
            color: #888;
        }
        .team-top-performer strong { color: #fff; }

        /* Top Performers */
        .top-performers-grid {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
            gap: 15px;
        }
        .top-performer-card {
            background: rgba(255,255,255,0.03);
            border-radius: 12px;
            padding: 20px;
            border: 1px solid rgba(255,255,255,0.1);
            display: flex;
            align-items: center;
            gap: 15px;
        }
        .top-performer-icon {
            font-size: 32px;
        }
        .top-performer-info h4 {
            font-size: 12px;
            color: #888;
            text-transform: uppercase;
            letter-spacing: 0.5px;
            margin-bottom: 5px;
        }
        .top-performer-name {
            font-size: 16px;
            font-weight: 600;
            color: #fff;
        }
        .top-performer-meta {
            font-size: 12px;
            color: #888;
        }
        .top-performer-value {
            font-size: 14px;
            color: #ba68c8;
            font-weight: 500;
            margin-top: 4px;
        }
    </style>
</head>
<body>
    <div class="container">
        <a href="index.html" class="back-link">← На главную</a>

        <div class="header">
            <h1>🌐 $title</h1>
            <p class="subtitle">${displayFormatter.format(result.periodStart)} — ${displayFormatter.format(result.periodEnd)}</p>
        </div>

        <div class="summary-section">
            <div class="summary-grid">
                <div class="summary-card highlight">
                    <div class="summary-value">${result.aggregatedLeaderboard.firstOrNull()?.engagementScore?.toInt() ?: 0}</div>
                    <div class="summary-label">Лидер по очкам</div>
                </div>
                <div class="summary-card">
                    <div class="summary-value">${result.totalReviewers}</div>
                    <div class="summary-label">Ревьюверов</div>
                </div>
                <div class="summary-card">
                    <div class="summary-value">${result.totalMrCount}</div>
                    <div class="summary-label">MR всего</div>
                </div>
                <div class="summary-card">
                    <div class="summary-value">${result.teamComparison.size}</div>
                    <div class="summary-label">Команд</div>
                </div>
                <div class="summary-card">
                    <div class="summary-value">${result.aggregatedLeaderboard.sumOf { it.badges.size }}</div>
                    <div class="summary-label">Бейджей earned</div>
                </div>
            </div>
        </div>

        <h2 class="section-title">🏆 Общий лидерборд</h2>
        <div class="leaderboard-container">
            <table class="leaderboard-table">
                <thead>
                    <tr>
                        <th>#</th>
                        <th>Ревьювер</th>
                        <th>Команда</th>
                        <th>Score</th>
                        <th style="text-align:center;">Аппрувы</th>
                        <th style="text-align:center;">Треды</th>
                        <th style="text-align:center;">Комменты</th>
                        <th style="text-align:center;">Coverage</th>
                        <th style="text-align:center;">Diversity</th>
                        <th style="text-align:center;">Streak</th>
                        <th>Бейджи</th>
                    </tr>
                </thead>
                <tbody>
                    ${result.aggregatedLeaderboard.mapIndexed { index, entry ->
                        generateLeaderboardRow(entry, index)
                    }.joinToString("\n")}
                </tbody>
            </table>
        </div>

        <h2 class="section-title">📊 Сравнение команд</h2>
        <div class="comparison-grid">
            ${result.teamComparison.map { team ->
                generateTeamCard(team, result.projectNames)
            }.joinToString("\n")}
        </div>

        <h2 class="section-title">🌟 Топ по категориям</h2>
        <div class="top-performers-grid">
            ${result.topPerformers.map { performer ->
                generateTopPerformerCard(performer)
            }.joinToString("\n")}
        </div>
    </div>
</body>
</html>
""".trimIndent()
    }

    private fun generateLeaderboardRow(entry: CrossTeamLeaderboardEntry, index: Int): String {
        val positionClass = when (index) {
            0 -> "gold"
            1 -> "silver"
            2 -> "bronze"
            else -> "normal"
        }
        val rowClass = if (index < 3) "top-3" else ""

        val initials = entry.user.name.split(" ").map { it.first() }.take(2).joinToString("")

        return """
        <tr class="$rowClass">
            <td><div class="position $positionClass">${index + 1}</div></td>
            <td>
                <div class="user-cell">
                    <div class="user-avatar">$initials</div>
                    <div>
                        <div class="user-name">${escapeHtml(entry.user.name)}</div>
                        <div class="user-username">@${escapeHtml(entry.user.username)}</div>
                    </div>
                </div>
            </td>
            <td><span class="team-badge">${escapeHtml(entry.teamName)}</span></td>
            <td><div class="score-cell">${String.format(Locale.US, "%.0f", entry.engagementScore)}</div></td>
            <td class="metric-cell"><div class="metric-value">${entry.approves}</div></td>
            <td class="metric-cell"><div class="metric-value">${entry.threads}</div></td>
            <td class="metric-cell"><div class="metric-value">${entry.comments}</div></td>
            <td class="metric-cell"><div class="metric-value">${String.format(Locale.US, "%.0f%%", entry.mrCoverage)}</div></td>
            <td class="metric-cell"><div class="metric-value">${String.format(Locale.US, "%.0f%%", entry.authorDiversity)}</div></td>
            <td class="metric-cell"><div class="metric-value">${entry.streak}🔥</div></td>
            <td>${entry.badges.take(3).joinToString(" ") { it.displayIcon }}</td>
        </tr>
        """
    }

    private fun generateTeamCard(team: TeamComparisonStats, projectNames: Map<Long, String>): String {
        return """
        <div class="team-card">
            <div class="team-card-header">
                <div class="team-name">${escapeHtml(team.projectName)}</div>
                <div class="team-score">${String.format(Locale.US, "%.0f", team.teamScore)}</div>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">MRs</span>
                <span class="team-stat-value">${team.totalMrs}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Reviews</span>
                <span class="team-stat-value">${team.totalReviews}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Аппрувы</span>
                <span class="team-stat-value">${team.totalApproves}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Треды</span>
                <span class="team-stat-value">${team.totalThreads}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Avg Response</span>
                <span class="team-stat-value">${team.avgResponseTime?.let { formatDuration(it) } ?: "н/д"}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Quality Score</span>
                <span class="team-stat-value">${String.format(Locale.US, "%.1f", team.qualityScore)}</span>
            </div>
            <div class="team-stat">
                <span class="team-stat-label">Бейджи</span>
                <span class="team-stat-value">${team.badgesEarned}</span>
            </div>
            <div class="team-top-performer">
                🏆 Топ: <strong>${team.topPerformer?.name ?: "н/д"}</strong> (${String.format(Locale.US, "%.0f", team.topPerformerScore)} очков)
            </div>
        </div>
        """
    }

    private fun generateTopPerformerCard(performer: TopPerformerByCategory): String {
        return """
        <div class="top-performer-card">
            <div class="top-performer-icon">${performer.categoryIcon}</div>
            <div class="top-performer-info">
                <h4>${performer.category}</h4>
                <div class="top-performer-name">${escapeHtml(performer.user.name)}</div>
                <div class="top-performer-meta">${escapeHtml(performer.teamName)}</div>
                <div class="top-performer-value">${performer.valueText}</div>
            </div>
        </div>
        """
    }

    private fun formatDuration(duration: Duration): String {
        val hours = duration.toHours()
        return when {
            hours < 1 -> "${duration.toMinutes()}м"
            hours < 24 -> "${hours}ч"
            else -> "${hours / 24}д ${hours % 24}ч"
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
