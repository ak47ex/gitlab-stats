package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.DeveloperXP
import com.suenara.gitlabstats.model.TeamAchievementStatus
import com.suenara.gitlabstats.model.TeamAchievementsResult
import com.suenara.gitlabstats.model.UserQuestStatus
import com.suenara.gitlabstats.util.StreakCalculator
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * Generates a comprehensive gamification report with XP, levels, quests, and team achievements.
 */
class GenerateGamificationReport {

    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    suspend operator fun invoke(
        fileName: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        questStatuses: List<UserQuestStatus>,
        teamAchievements: TeamAchievementsResult,
        title: String = "Gamification Report",
        dateRange: Pair<LocalDate, LocalDate>? = null
    ) {
        val xpCalculator = CalculateDeveloperXP()
        val userXps = stats.associateWith { xpCalculator(it) }

        val html = generateHtml(title, stats, userXps, questStatuses, teamAchievements, dateRange)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(
        title: String,
        stats: Collection<GetFullUserStats.UserFullStats>,
        userXps: Map<GetFullUserStats.UserFullStats, DeveloperXP>,
        questStatuses: List<UserQuestStatus>,
        teamAchievements: TeamAchievementsResult,
        dateRange: Pair<LocalDate, LocalDate>?
    ): String {
        val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM")

        val (startDate, endDate) = dateRange ?: run {
            val allDates = stats.flatMap { it.dailyActivity.keys }
            (allDates.minOrNull() ?: LocalDate.now().minusMonths(1)) to (allDates.maxOrNull() ?: LocalDate.now())
        }

        val sortedStats = stats.sortedByDescending { userXps[it]?.xp ?: 0 }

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

        /* Team Section */
        .team-section {
            background: rgba(255, 255, 255, 0.05);
            border-radius: 16px;
            padding: 30px;
            margin-bottom: 30px;
            border: 1px solid rgba(255, 255, 255, 0.1);
            max-width: 1400px;
            margin-left: auto;
            margin-right: auto;
        }
        .team-header {
            display: flex;
            justify-content: space-between;
            align-items: center;
            margin-bottom: 25px;
        }
        .team-title { font-size: 24px; font-weight: bold; color: #fff; }
        .team-level {
            background: linear-gradient(135deg, #FFD700 0%, #FFA500 100%);
            color: #000;
            padding: 10px 20px;
            border-radius: 20px;
            font-weight: bold;
        }
        .achievements-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
            gap: 15px;
        }
        .achievement-card {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 12px;
            padding: 20px;
            border: 1px solid rgba(255, 255, 255, 0.05);
        }
        .achievement-card.achieved {
            background: rgba(79, 195, 247, 0.1);
            border-color: rgba(79, 195, 247, 0.3);
        }
        .achievement-header {
            display: flex;
            align-items: center;
            gap: 10px;
            margin-bottom: 10px;
        }
        .achievement-icon { font-size: 28px; }
        .achievement-name { font-weight: bold; color: #fff; }
        .achievement-desc { font-size: 12px; color: #888; }
        .achievement-progress {
            height: 6px;
            background: rgba(255, 255, 255, 0.1);
            border-radius: 3px;
            margin-top: 10px;
            overflow: hidden;
        }
        .achievement-progress-bar {
            height: 100%;
            border-radius: 3px;
            transition: width 0.3s;
        }
        .achievement-card.achieved .achievement-progress-bar {
            background: linear-gradient(90deg, #4CAF50, #8BC34A);
        }
        .achievement-card:not(.achieved) .achievement-progress-bar {
            background: #4fc3f7;
        }
        .achievement-text { font-size: 11px; color: #666; margin-top: 8px; }

        /* Leaderboard */
        .leaderboard-section {
            max-width: 1400px;
            margin: 0 auto 30px auto;
        }
        .section-title {
            font-size: 20px;
            color: #fff;
            margin-bottom: 20px;
            display: flex;
            align-items: center;
            gap: 10px;
        }
        .leaderboard-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(380px, 1fr));
            gap: 20px;
        }
        .player-card {
            background: rgba(255, 255, 255, 0.05);
            border-radius: 16px;
            padding: 20px;
            border: 1px solid rgba(255, 255, 255, 0.1);
            position: relative;
        }
        .player-card.top-1 { border-color: #FFD700; }
        .player-card.top-2 { border-color: #C0C0C0; }
        .player-card.top-3 { border-color: #CD7F32; }
        .rank-badge {
            position: absolute;
            top: -10px;
            right: -10px;
            width: 36px;
            height: 36px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-weight: bold;
            font-size: 16px;
        }
        .rank-1 { background: linear-gradient(135deg, #FFD700, #FFA500); color: #000; }
        .rank-2 { background: linear-gradient(135deg, #C0C0C0, #A0A0A0); color: #000; }
        .rank-3 { background: linear-gradient(135deg, #CD7F32, #8B4513); color: #fff; }
        .rank-other { background: rgba(255, 255, 255, 0.1); color: #888; }

        .player-header {
            display: flex;
            align-items: center;
            gap: 15px;
            margin-bottom: 15px;
        }
        .player-avatar {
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
        .player-avatar img {
            width: 100%;
            height: 100%;
            border-radius: 50%;
            object-fit: cover;
        }
        .player-info { flex: 1; }
        .player-name { color: #fff; font-weight: bold; font-size: 16px; }
        .player-username { color: #888; font-size: 13px; }
        .player-class {
            display: inline-flex;
            align-items: center;
            gap: 5px;
            padding: 4px 10px;
            border-radius: 12px;
            font-size: 12px;
            margin-top: 5px;
        }

        .level-section {
            background: rgba(0, 0, 0, 0.2);
            border-radius: 10px;
            padding: 15px;
            margin-bottom: 15px;
        }
        .level-header {
            display: flex;
            justify-content: space-between;
            margin-bottom: 10px;
        }
        .level-number { font-size: 24px; font-weight: bold; color: #4fc3f7; }
        .level-xp { color: #888; font-size: 12px; }
        .level-progress {
            height: 8px;
            background: rgba(255, 255, 255, 0.1);
            border-radius: 4px;
            overflow: hidden;
        }
        .level-progress-bar {
            height: 100%;
            background: linear-gradient(90deg, #4fc3f7, #7c4dff);
            border-radius: 4px;
        }
        .level-next {
            text-align: right;
            font-size: 11px;
            color: #666;
            margin-top: 5px;
        }

        .xp-breakdown {
            display: grid;
            grid-template-columns: repeat(3, 1fr);
            gap: 8px;
            margin-bottom: 15px;
        }
        .xp-item {
            text-align: center;
            padding: 8px;
            background: rgba(255, 255, 255, 0.03);
            border-radius: 8px;
        }
        .xp-value { font-weight: bold; color: #4fc3f7; font-size: 14px; }
        .xp-label { font-size: 10px; color: #666; margin-top: 2px; }
        .xp-item.positive .xp-value { color: #4CAF50; }
        .xp-item.negative .xp-value { color: #f44336; }

        /* Quests */
        .quests-section {
            margin-top: 15px;
        }
        .quests-title { font-size: 14px; color: #888; margin-bottom: 10px; }
        .quests-grid {
            display: flex;
            flex-wrap: wrap;
            gap: 8px;
        }
        .quest-badge {
            display: inline-flex;
            align-items: center;
            gap: 5px;
            padding: 6px 12px;
            border-radius: 15px;
            font-size: 12px;
            background: rgba(255, 255, 255, 0.05);
            border: 1px solid rgba(255, 255, 255, 0.1);
        }
        .quest-badge.completed {
            background: rgba(76, 175, 80, 0.15);
            border-color: rgba(76, 175, 80, 0.3);
        }
        .quest-badge.near-completion {
            background: rgba(255, 193, 7, 0.15);
            border-color: rgba(255, 193, 7, 0.3);
        }

        /* Stats */
        .stats-mini {
            display: flex;
            gap: 15px;
            margin-top: 10px;
            padding-top: 10px;
            border-top: 1px solid rgba(255, 255, 255, 0.05);
        }
        .stat-mini {
            text-align: center;
        }
        .stat-mini-value { font-weight: bold; color: #fff; }
        .stat-mini-label { font-size: 10px; color: #666; }
    </style>
</head>
<body>
    <h1>$title</h1>
    <p class="subtitle">${displayFormatter.format(startDate)} — ${displayFormatter.format(endDate)} • ${stats.size} игроков</p>

    ${generateTeamSection(teamAchievements)}

    <div class="leaderboard-section">
        <div class="section-title">🏆 Лидерборд</div>
        <div class="leaderboard-grid">
            ${sortedStats.mapIndexed { index, userStats ->
                generatePlayerCard(index + 1, userStats, userXps[userStats]!!, questStatuses.find { it.user.id == userStats.user.id })
            }.joinToString("\n")}
        </div>
    </div>
</body>
</html>
        """.trimIndent()
    }

    private fun generateTeamSection(teamAchievements: TeamAchievementsResult): String {
        val achievedCount = teamAchievements.achievements.count { it.achieved }

        return """
        <div class="team-section">
            <div class="team-header">
                <div class="team-title">🏰 Командные достижения</div>
                <div class="team-level">Уровень команды: ${teamAchievements.teamLevel} • $achievedCount/${teamAchievements.achievements.size}</div>
            </div>
            <div class="achievements-grid">
                ${teamAchievements.achievements.map { achievement ->
                    generateAchievementCard(achievement)
                }.joinToString("\n")}
            </div>
        </div>
        """
    }

    private fun generateAchievementCard(achievement: TeamAchievementStatus): String {
        val achieved = achievement.achieved
        val progressPercent = (achievement.progress * 100).toInt()

        return """
        <div class="achievement-card ${if (achieved) "achieved" else ""}">
            <div class="achievement-header">
                <span class="achievement-icon">${achievement.achievement.icon}</span>
                <div>
                    <div class="achievement-name">${achievement.achievement.displayName}</div>
                    <div class="achievement-desc">${achievement.achievement.description}</div>
                </div>
            </div>
            <div class="achievement-progress">
                <div class="achievement-progress-bar" style="width: $progressPercent%"></div>
            </div>
            <div class="achievement-text">${achievement.progressText}</div>
        </div>
        """
    }

    private fun generatePlayerCard(
        rank: Int,
        stats: GetFullUserStats.UserFullStats,
        xp: DeveloperXP,
        questStatus: UserQuestStatus?
    ): String {
        val initials = stats.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        val rankClass = when (rank) {
            1 -> "rank-1"
            2 -> "rank-2"
            3 -> "rank-3"
            else -> "rank-other"
        }
        val cardClass = when (rank) {
            1 -> "top-1"
            2 -> "top-2"
            3 -> "top-3"
            else -> ""
        }

        val completedQuests = questStatus?.quests?.filter { it.completed } ?: emptyList()
        val nearCompletionQuests = questStatus?.quests?.filter { !it.completed && it.progress >= 0.8 } ?: emptyList()

        return """
        <div class="player-card $cardClass">
            <div class="rank-badge $rankClass">$rank</div>
            <div class="player-header">
                <div class="player-avatar">${generateAvatarHtml(stats.user.avatarUrl, initials)}</div>
                <div class="player-info">
                    <div class="player-name">${escapeHtml(stats.user.name)}</div>
                    <div class="player-username">@${escapeHtml(stats.user.username)}</div>
                    <div class="player-class" style="background: ${xp.developerClass.color}33; color: ${xp.developerClass.color}">
                        ${xp.developerClass.icon} ${xp.developerClass.displayName}
                    </div>
                </div>
            </div>

            <div class="level-section">
                <div class="level-header">
                    <div>
                        <span class="level-number">${xp.level}</span>
                        <span style="color: #666; font-size: 14px;"> уровень</span>
                    </div>
                    <div class="level-xp">${String.format("%,d", xp.xp)} XP</div>
                </div>
                <div class="level-progress">
                    <div class="level-progress-bar" style="width: ${String.format("%.1f", xp.progressPercent)}%"></div>
                </div>
                <div class="level-next">${String.format("%,d", xp.xpToNextLevel)} XP до следующего уровня</div>
            </div>

            <div class="xp-breakdown">
                <div class="xp-item positive">
                    <div class="xp-value">+${xp.breakdown.mrMerged}</div>
                    <div class="xp-label">MR</div>
                </div>
                <div class="xp-item positive">
                    <div class="xp-value">+${xp.breakdown.locAdded + xp.breakdown.locDeleted}</div>
                    <div class="xp-label">LOC</div>
                </div>
                <div class="xp-item ${if (xp.breakdown.threadsReceived < 0) "negative" else "positive"}">
                    <div class="xp-value">${xp.breakdown.threadsReceived}</div>
                    <div class="xp-label">Треды</div>
                </div>
                <div class="xp-item positive">
                    <div class="xp-value">+${xp.breakdown.qualityBonus}</div>
                    <div class="xp-label">Quality</div>
                </div>
                <div class="xp-item positive">
                    <div class="xp-value">+${xp.breakdown.streakBonus}</div>
                    <div class="xp-label">Streak</div>
                </div>
                <div class="xp-item positive">
                    <div class="xp-value">+${xp.breakdown.approves + xp.breakdown.threads + xp.breakdown.comments}</div>
                    <div class="xp-label">Review</div>
                </div>
            </div>

            <div class="quests-section">
                <div class="quests-title">Квесты (${completedQuests.size} выполнено)</div>
                <div class="quests-grid">
                    ${completedQuests.take(5).map { q ->
                        """<span class="quest-badge completed">${q.quest.icon} ${q.quest.name}</span>"""
                    }.joinToString("\n")}
                    ${nearCompletionQuests.take(3).map { q ->
                        """<span class="quest-badge near-completion">${q.quest.icon} ${q.quest.name} (${(q.progress * 100).toInt()}%)</span>"""
                    }.joinToString("\n")}
                </div>
            </div>

            <div class="stats-mini">
                <div class="stat-mini">
                    <div class="stat-mini-value">${stats.mrMerged}</div>
                    <div class="stat-mini-label">MR</div>
                </div>
                <div class="stat-mini">
                    <div class="stat-mini-value">${stats.locTotal}</div>
                    <div class="stat-mini-label">LOC</div>
                </div>
                <div class="stat-mini">
                    <div class="stat-mini-value">${String.format("%.0f", stats.qualityScore)}%</div>
                    <div class="stat-mini-label">Quality</div>
                </div>
                <div class="stat-mini">
                    <div class="stat-mini-value">${StreakCalculator.calculateCurrentStreak(stats.dailyActivity, LocalDate.now())}</div>
                    <div class="stat-mini-label">Streak</div>
                </div>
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

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
