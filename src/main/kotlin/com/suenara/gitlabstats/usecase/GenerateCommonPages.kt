package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.Badge
import com.suenara.gitlabstats.model.Quest
import com.suenara.gitlabstats.model.QuestPeriod
import com.suenara.gitlabstats.model.TeamAchievement
import java.io.File

/**
 * Generates common reference pages: badges.html, quests.html, team-achievements.html
 */
class GenerateCommonPages {

    operator fun invoke(outputPath: String = "reports") {
        generateBadgesPage(outputPath)
        generateQuestsPage(outputPath)
        generateTeamAchievementsPage(outputPath)
    }

    private fun generateBadgesPage(outputPath: String) {
        val html = generateBadgesHtml()
        File("$outputPath/badges.html").writeText(html)
    }

    private fun generateQuestsPage(outputPath: String) {
        val html = generateQuestsHtml()
        File("$outputPath/quests.html").writeText(html)
    }

    private fun generateTeamAchievementsPage(outputPath: String) {
        val html = generateTeamAchievementsHtml()
        File("$outputPath/team-achievements.html").writeText(html)
    }

    private fun generateBadgesHtml(): String {
        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Бейджи и уровни - Team Statistics Portal</title>
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
            background: linear-gradient(135deg, #0f0f23 0%, #1a1a3e 100%);
            color: #e0e0e0;
            min-height: 100vh;
            padding: 20px;
        }
        .container { max-width: 1200px; margin: 0 auto; }

        .header {
            text-align: center;
            margin-bottom: 40px;
        }
        .header h1 {
            font-size: 32px;
            background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
            margin-bottom: 10px;
        }
        .header p { color: #888; }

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

        .badge-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(350px, 1fr));
            gap: 20px;
        }

        .badge-card {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 16px;
            padding: 24px;
            border: 1px solid rgba(255, 255, 255, 0.1);
        }

        .badge-header {
            display: flex;
            align-items: center;
            gap: 15px;
            margin-bottom: 15px;
        }
        .badge-icon {
            font-size: 36px;
        }
        .badge-info h3 {
            font-size: 18px;
            color: #fff;
            margin-bottom: 4px;
        }
        .badge-description {
            font-size: 13px;
            color: #888;
        }

        .easter-egg {
            background: linear-gradient(135deg, rgba(255, 215, 0, 0.1), rgba(124, 77, 255, 0.1));
            border-radius: 8px;
            padding: 10px 12px;
            margin: 15px 0;
            font-size: 12px;
            color: #ffd700;
            font-style: italic;
        }

        .levels-section h4 {
            font-size: 12px;
            text-transform: uppercase;
            letter-spacing: 1px;
            color: #888;
            margin-bottom: 12px;
        }

        .level-item {
            display: flex;
            align-items: center;
            justify-content: space-between;
            padding: 10px 12px;
            background: rgba(255, 255, 255, 0.02);
            border-radius: 8px;
            margin-bottom: 8px;
        }
        .level-info {
            display: flex;
            align-items: center;
            gap: 10px;
        }
        .level-icon { font-size: 20px; }
        .level-name { font-size: 14px; }
        .level-threshold {
            font-size: 12px;
            color: #888;
            background: rgba(255, 255, 255, 0.1);
            padding: 4px 10px;
            border-radius: 12px;
        }

        .level-1 { border-left: 3px solid #cd7f32; }
        .level-2 { border-left: 3px solid #c0c0c0; }
        .level-3 { border-left: 3px solid #ffd700; }
        .level-4 { border-left: 3px solid #4fc3f7; }
        .level-5 { border-left: 3px solid #7c4dff; }
    </style>
</head>
<body>
    <div class="container">
        <a href="index.html" class="back-link">← На главную</a>

        <div class="header">
            <h1>🏆 Бейджи и уровни</h1>
            <p>17 типов бейджей с 5 уровнями каждый — справочник по системе геймификации</p>
        </div>

        <div class="badge-grid">
            ${Badge.entries.map { badge ->
                """
                <div class="badge-card">
                    <div class="badge-header">
                        <span class="badge-icon">${badge.icon}</span>
                        <div class="badge-info">
                            <h3>${badge.displayName}</h3>
                            <div class="badge-description">${badge.description}</div>
                        </div>
                    </div>
                    ${badge.easterEgg?.let { """<div class="easter-egg">💬 $it</div>""" } ?: ""}
                    <div class="levels-section">
                        <h4>Уровни</h4>
                        ${badge.levels.mapIndexed { index, level ->
                            val levelClass = "level-${level.level}"
                            """<div class="level-item $levelClass">
                                <div class="level-info">
                                    <span class="level-icon">${level.icon}</span>
                                    <span class="level-name">${level.title}</span>
                                </div>
                                <span class="level-threshold">${if (badge == Badge.SPEEDY_REVIEWER) "≤" else "≥"} ${formatThreshold(level.threshold, badge)}</span>
                            </div>"""
                        }.joinToString("\n")}
                    </div>
                </div>
                """
            }.joinToString("\n")}
        </div>
    </div>
</body>
</html>
""".trimIndent()
    }

    private fun formatThreshold(threshold: Double, badge: Badge): String {
        return when (badge) {
            Badge.SPEEDY_REVIEWER -> "${threshold}ч"
            Badge.MR_HUNTER, Badge.TEAM_PLAYER, Badge.MENTOR, Badge.QUALITY_GUARDIAN -> "${threshold.toInt()}%"
            else -> threshold.toInt().toString()
        }
    }

    private fun generateQuestsHtml(): String {
        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Квесты - Team Statistics Portal</title>
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
            background: linear-gradient(135deg, #0f0f23 0%, #1a1a3e 100%);
            color: #e0e0e0;
            min-height: 100vh;
            padding: 20px;
        }
        .container { max-width: 1000px; margin: 0 auto; }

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

        .header {
            text-align: center;
            margin-bottom: 40px;
        }
        .header h1 {
            font-size: 32px;
            background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
            margin-bottom: 10px;
        }
        .header p { color: #888; }

        .period-section {
            margin-bottom: 40px;
        }
        .period-title {
            font-size: 20px;
            color: #fff;
            margin-bottom: 20px;
            display: flex;
            align-items: center;
            gap: 10px;
        }
        .period-icon { font-size: 24px; }

        .quests-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
            gap: 15px;
        }

        .quest-card {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 12px;
            padding: 20px;
            border: 1px solid rgba(255, 255, 255, 0.1);
            display: flex;
            align-items: flex-start;
            gap: 15px;
        }

        .quest-icon {
            font-size: 32px;
            flex-shrink: 0;
        }

        .quest-info h3 {
            font-size: 16px;
            color: #fff;
            margin-bottom: 5px;
        }
        .quest-description {
            font-size: 13px;
            color: #888;
            margin-bottom: 10px;
        }
        .quest-xp {
            display: inline-block;
            background: linear-gradient(135deg, #ffd700, #ff8c00);
            color: #000;
            padding: 4px 12px;
            border-radius: 12px;
            font-size: 13px;
            font-weight: bold;
        }
    </style>
</head>
<body>
    <div class="container">
        <a href="index.html" class="back-link">← На главную</a>

        <div class="header">
            <h1>⚔️ Квесты</h1>
            <p>Система квестов для мотивации и развития навыков</p>
        </div>

        ${generateQuestsByPeriod(QuestPeriod.WEEKLY, "📅 Недельные квесты")}
        ${generateQuestsByPeriod(QuestPeriod.MONTHLY, "📆 Месячные квесты")}
        ${generateQuestsByPeriod(QuestPeriod.ONE_TIME, "⭐ Особые достижения")}
    </div>
</body>
</html>
""".trimIndent()
    }

    private fun generateQuestsByPeriod(period: QuestPeriod, title: String): String {
        val quests = Quest.ALL.filter { it.period == period }
        val periodIcon = when (period) {
            QuestPeriod.DAILY -> "🌅"
            QuestPeriod.WEEKLY -> "📅"
            QuestPeriod.MONTHLY -> "📆"
            QuestPeriod.ONE_TIME -> "⭐"
        }

        return """
        <div class="period-section">
            <h2 class="period-title"><span class="period-icon">$periodIcon</span> $title</h2>
            <div class="quests-grid">
                ${quests.map { quest ->
                    """
                    <div class="quest-card">
                        <span class="quest-icon">${quest.icon}</span>
                        <div class="quest-info">
                            <h3>${quest.name}</h3>
                            <div class="quest-description">${quest.description}</div>
                            <span class="quest-xp">+${quest.xpReward} XP</span>
                        </div>
                    </div>
                    """
                }.joinToString("\n")}
            </div>
        </div>
        """
    }

    private fun generateTeamAchievementsHtml(): String {
        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Командные достижения - Team Statistics Portal</title>
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
            background: linear-gradient(135deg, #0f0f23 0%, #1a1a3e 100%);
            color: #e0e0e0;
            min-height: 100vh;
            padding: 20px;
        }
        .container { max-width: 1000px; margin: 0 auto; }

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

        .header {
            text-align: center;
            margin-bottom: 40px;
        }
        .header h1 {
            font-size: 32px;
            background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
            margin-bottom: 10px;
        }
        .header p { color: #888; }

        .achievements-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
            gap: 20px;
        }

        .achievement-card {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 16px;
            padding: 24px;
            border: 1px solid rgba(255, 255, 255, 0.1);
            text-align: center;
            transition: all 0.2s;
        }
        .achievement-card:hover {
            background: rgba(255, 255, 255, 0.05);
            transform: translateY(-2px);
        }

        .achievement-icon {
            font-size: 48px;
            margin-bottom: 15px;
        }

        .achievement-name {
            font-size: 18px;
            font-weight: 600;
            color: #fff;
            margin-bottom: 10px;
        }

        .achievement-description {
            font-size: 13px;
            color: #888;
            line-height: 1.5;
        }

        .achievement-color-bar {
            height: 4px;
            border-radius: 2px;
            margin-top: 15px;
        }
    </style>
</head>
<body>
    <div class="container">
        <a href="index.html" class="back-link">← На главную</a>

        <div class="header">
            <h1>🤝 Командные достижения</h1>
            <p>Коллективные достижения, требующие командной работы</p>
        </div>

        <div class="achievements-grid">
            ${TeamAchievement.entries.map { achievement ->
                """
                <div class="achievement-card">
                    <div class="achievement-icon">${achievement.icon}</div>
                    <div class="achievement-name">${achievement.displayName}</div>
                    <div class="achievement-description">${achievement.description}</div>
                    <div class="achievement-color-bar" style="background: ${achievement.color}"></div>
                </div>
                """
            }.joinToString("\n")}
        </div>
    </div>
</body>
</html>
""".trimIndent()
    }
}
