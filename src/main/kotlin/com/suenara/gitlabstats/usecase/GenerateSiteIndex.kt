package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.ReportCategory
import com.suenara.gitlabstats.model.ReportMetadata
import com.suenara.gitlabstats.storage.ReportRegistry
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeHtml
import com.suenara.gitlabstats.usecase.html.ReportScripts
import com.suenara.gitlabstats.usecase.html.ReportStyles
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Generates the main index.html page with navigation by projects.
 */
class GenerateSiteIndex {

    private val dateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm")
        .withZone(ZoneId.systemDefault())
    private val shortDateFormatter = DateTimeFormatter.ofPattern("dd MMM")
        .withZone(ZoneId.systemDefault())

    operator fun invoke(
        registry: ReportRegistry,
        siteTitle: String = "Team Statistics Portal",
        outputPath: String = "reports"
    ) {
        val reports = registry.getAll()
        val groupedByProject = registry.getGroupedByProject()
        val recentReports = registry.getRecent(6)

        val html = generateHtml(siteTitle, reports, groupedByProject, recentReports)

        val file = File("$outputPath/index.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(
        title: String,
        allReports: List<ReportMetadata>,
        groupedByProject: Map<String, List<ReportMetadata>>,
        recentReports: List<ReportMetadata>
    ): String {
        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>$title</title>
    <style>
        ${ReportStyles.RESET_CSS}
        ${ReportStyles.rootPalette()}
        body {
            ${ReportStyles.BODY_DARK_CSS}
            display: flex;
        }

        /* Sidebar Navigation */
        .sidebar {
            width: 280px;
            background: rgba(0, 0, 0, 0.3);
            border-right: 1px solid rgba(255, 255, 255, 0.1);
            padding: 20px;
            position: fixed;
            height: 100vh;
            overflow-y: auto;
        }
        .sidebar-header {
            font-size: 20px;
            font-weight: bold;
            margin-bottom: 30px;
            padding-bottom: 15px;
            border-bottom: 1px solid rgba(255, 255, 255, 0.1);
            background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);
            -webkit-background-clip: text;
            -webkit-text-fill-color: transparent;
            background-clip: text;
        }
        .nav-section {
            margin-bottom: 25px;
        }
        .nav-section-title {
            font-size: 11px;
            text-transform: uppercase;
            letter-spacing: 1px;
            color: #888;
            margin-bottom: 10px;
            padding-left: 10px;
        }
        .nav-project {
            margin-bottom: 15px;
        }
        .nav-project-name {
            font-size: 14px;
            font-weight: 600;
            color: #fff;
            padding: 8px 10px;
            border-radius: 6px;
            cursor: pointer;
            display: flex;
            align-items: center;
            gap: 8px;
            transition: background 0.2s;
        }
        .nav-project-name:hover {
            background: rgba(255, 255, 255, 0.05);
        }
        .nav-project-icon {
            font-size: 16px;
        }
        .nav-reports {
            margin-left: 18px;
            border-left: 2px solid rgba(255, 255, 255, 0.1);
            padding-left: 10px;
        }
        .nav-report {
            display: block;
            padding: 6px 10px;
            color: #aaa;
            text-decoration: none;
            font-size: 13px;
            border-radius: 4px;
            transition: all 0.2s;
        }
        .nav-report:hover {
            color: #fff;
            background: rgba(255, 255, 255, 0.05);
        }
        .nav-report-badge {
            display: inline-block;
            font-size: 10px;
            padding: 2px 6px;
            border-radius: 10px;
            margin-left: 6px;
            opacity: 0.7;
        }
        .badge-leaderboard { background: #4fc3f7; color: #000; }
        .badge-user-stats { background: #81c784; color: #000; }
        .badge-gamification { background: #ffd700; color: #000; }
        .badge-cross-team { background: #ba68c8; color: #fff; }
        .badge-llm { background: #ff8a65; color: #000; }
        .badge-other { background: #90a4ae; color: #000; }

        /* Reference Links */
        .reference-links {
            margin-top: auto;
            padding-top: 20px;
            border-top: 1px solid rgba(255, 255, 255, 0.1);
        }
        .reference-link {
            display: block;
            padding: 10px;
            color: #aaa;
            text-decoration: none;
            border-radius: 6px;
            margin-bottom: 5px;
            transition: all 0.2s;
        }
        .reference-link:hover {
            color: #fff;
            background: rgba(255, 255, 255, 0.05);
        }
        .reference-icon {
            margin-right: 10px;
        }

        /* Main Content */
        .main {
            margin-left: 280px;
            flex: 1;
            padding: 30px;
        }

        /* Header */
        .page-header {
            margin-bottom: 30px;
        }
        .page-title {
            font-size: 28px;
            font-weight: bold;
            margin-bottom: 8px;
        }
        .page-subtitle {
            color: #888;
            font-size: 14px;
        }

        /* Recent Reports Grid */
        .recent-section {
            margin-bottom: 40px;
        }
        .section-title {
            font-size: 18px;
            font-weight: 600;
            margin-bottom: 20px;
            color: #fff;
        }
        .reports-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
            gap: 20px;
        }
        .report-card {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 12px;
            padding: 20px;
            border: 1px solid rgba(255, 255, 255, 0.1);
            transition: all 0.2s;
            text-decoration: none;
            color: inherit;
            display: block;
        }
        .report-card:hover {
            background: rgba(255, 255, 255, 0.05);
            border-color: rgba(255, 255, 255, 0.2);
            transform: translateY(-2px);
        }
        .report-card-header {
            display: flex;
            align-items: center;
            gap: 10px;
            margin-bottom: 12px;
        }
        .report-card-icon {
            font-size: 24px;
        }
        .report-card-title {
            font-size: 16px;
            font-weight: 600;
            color: #fff;
        }
        .report-card-meta {
            display: flex;
            gap: 15px;
            flex-wrap: wrap;
            font-size: 12px;
            color: #888;
            margin-bottom: 10px;
        }
        .report-card-meta-item {
            display: flex;
            align-items: center;
            gap: 4px;
        }
        .report-card-project {
            background: rgba(79, 195, 247, 0.2);
            padding: 4px 10px;
            border-radius: 12px;
            font-size: 12px;
            color: #4fc3f7;
        }
        .report-card-date {
            font-size: 11px;
            color: #666;
        }

        /* All Reports Section */
        .all-reports-section {
            margin-top: 40px;
        }
        .project-group {
            margin-bottom: 30px;
        }
        .project-group-header {
            font-size: 16px;
            font-weight: 600;
            color: #fff;
            margin-bottom: 15px;
            padding-bottom: 10px;
            border-bottom: 1px solid rgba(255, 255, 255, 0.1);
        }
        .project-reports {
            display: flex;
            flex-direction: column;
            gap: 10px;
        }
        .project-report-item {
            display: flex;
            align-items: center;
            justify-content: space-between;
            padding: 12px 15px;
            background: rgba(255, 255, 255, 0.02);
            border-radius: 8px;
            text-decoration: none;
            color: inherit;
            transition: background 0.2s;
        }
        .project-report-item:hover {
            background: rgba(255, 255, 255, 0.05);
        }
        .project-report-info {
            display: flex;
            align-items: center;
            gap: 12px;
        }
        .project-report-icon {
            font-size: 18px;
        }
        .project-report-name {
            font-size: 14px;
            color: #e0e0e0;
        }
        .project-report-date {
            font-size: 12px;
            color: #888;
        }

        /* Empty State */
        .empty-state {
            text-align: center;
            padding: 60px 20px;
            color: #888;
        }
        .empty-icon {
            font-size: 48px;
            margin-bottom: 20px;
            opacity: 0.5;
        }

        /* Stats Summary */
        .stats-summary {
            display: flex;
            gap: 20px;
            margin-bottom: 30px;
            flex-wrap: wrap;
        }
        .stat-item {
            background: rgba(255, 255, 255, 0.03);
            padding: 15px 20px;
            border-radius: 10px;
            border: 1px solid rgba(255, 255, 255, 0.1);
        }
        .stat-value {
            font-size: 24px;
            font-weight: bold;
            color: #4fc3f7;
        }
        .stat-label {
            font-size: 12px;
            color: #888;
            margin-top: 4px;
        }

        /* Search */
        ${ReportStyles.SEARCH_INPUT_CSS}
        .search-container {
            margin-bottom: 25px;
        }
    </style>
</head>
<body>
    <aside class="sidebar">
        <div class="sidebar-header">📊 $title</div>

        <nav class="nav-section">
            <div class="nav-section-title">Отчёты по проектам</div>
            ${generateNavigation(groupedByProject)}
        </nav>

        <div class="reference-links">
            <a href="badges.html" class="reference-link">
                <span class="reference-icon">🏆</span> Бейджи и уровни
            </a>
            <a href="quests.html" class="reference-link">
                <span class="reference-icon">⚔️</span> Квесты
            </a>
            <a href="team-achievements.html" class="reference-link">
                <span class="reference-icon">🤝</span> Командные достижения
            </a>
        </div>
    </aside>

    <main class="main">
        <header class="page-header">
            <h1 class="page-title">📊 $title</h1>
            <p class="page-subtitle">Централизованный доступ ко всем отчётам и статистике</p>
        </header>

        ${if (allReports.isNotEmpty()) """
        <div class="stats-summary">
            <div class="stat-item">
                <div class="stat-value">${allReports.size}</div>
                <div class="stat-label">Всего отчётов</div>
            </div>
            <div class="stat-item">
                <div class="stat-value">${groupedByProject.keys.filter { it != "Cross-Team" }.size}</div>
                <div class="stat-label">Проектов</div>
            </div>
            <div class="stat-item">
                <div class="stat-value">${allReports.count { it.category == ReportCategory.CROSS_TEAM }}</div>
                <div class="stat-label">Cross-team отчётов</div>
            </div>
        </div>
        """ else ""}

        ${if (recentReports.isNotEmpty()) """
        <section class="recent-section">
            <h2 class="section-title">🕐 Недавние отчёты</h2>
            <div class="reports-grid">
                ${recentReports.map { generateReportCard(it) }.joinToString("\n")}
            </div>
        </section>
        """ else ""}

        <section class="all-reports-section">
            <h2 class="section-title">📁 Все отчёты</h2>
            ${if (allReports.isEmpty()) """
            <div class="empty-state">
                <div class="empty-icon">📭</div>
                <p>Пока нет сгенерированных отчётов</p>
                <p style="font-size: 12px; margin-top: 10px;">Запустите действия для генерации отчётов</p>
            </div>
            """ else """
            <div class="search-container">
                <input
                    type="text"
                    class="search-input"
                    placeholder="Поиск по названию или проекту..."
                    data-search-target=".project-report-item"
                    data-search-groups=".project-group"
                >
            </div>
            ${generateAllReports(groupedByProject)}
            """}
        </section>
    </main>

    <script>
        ${ReportScripts.SEARCH_FILTER_JS}
        initSearchFilters();
    </script>
</body>
</html>
""".trimIndent()
    }

    private fun generateNavigation(groupedByProject: Map<String, List<ReportMetadata>>): String {
        if (groupedByProject.isEmpty()) {
            return """<div style="color: #888; font-size: 13px; padding: 10px;">Нет отчётов</div>"""
        }

        // Sort projects: regular projects first, then Cross-Team
        val sortedProjects = groupedByProject.keys.sortedWith(compareBy<String> {
            if (it == "Cross-Team") 1 else 0
        })

        return sortedProjects.map { projectName ->
            val reports = groupedByProject[projectName] ?: emptyList()
            val icon = if (projectName == "Cross-Team") "🌐" else "📁"

            """
            <div class="nav-project">
                <div class="nav-project-name">
                    <span class="nav-project-icon">$icon</span>
                    ${escapeHtml(projectName)}
                </div>
                <div class="nav-reports">
                    ${reports.map { report ->
                        val badgeClass = getCategoryBadgeClass(report.category)
                        """<a href="${report.htmlFilePath}" class="nav-report">
                            ${escapeHtml(report.name)}
                            <span class="nav-report-badge $badgeClass">${getCategoryShortName(report.category)}</span>
                        </a>"""
                    }.joinToString("\n")}
                </div>
            </div>
            """
        }.joinToString("\n")
    }

    private fun generateReportCard(report: ReportMetadata): String {
        val icon = getCategoryIcon(report.category)
        val formattedDate = dateFormatter.format(report.generatedAt)

        return """
        <a href="${report.htmlFilePath}" class="report-card">
            <div class="report-card-header">
                <span class="report-card-icon">$icon</span>
                <div class="report-card-title">${escapeHtml(report.name)}</div>
            </div>
            <div class="report-card-meta">
                <span class="report-card-meta-item">📅 ${report.dateRange?.let {
                    "${shortDateFormatter.format(it.start.atStartOfDay(ZoneId.systemDefault()).toInstant())} - ${shortDateFormatter.format(it.end.atStartOfDay(ZoneId.systemDefault()).toInstant())}"
                } ?: "Весь период"}</span>
            </div>
            <div class="report-card-project">${escapeHtml(report.primaryProjectName)}</div>
            <div class="report-card-date">Сгенерирован: $formattedDate</div>
        </a>
        """
    }

    private fun generateAllReports(groupedByProject: Map<String, List<ReportMetadata>>): String {
        return groupedByProject.map { (projectName, reports) ->
            """
            <div class="project-group">
                <h3 class="project-group-header">📁 ${escapeHtml(projectName)} (${reports.size})</h3>
                <div class="project-reports">
                    ${reports.map { report ->
                        val icon = getCategoryIcon(report.category)
                        val formattedDate = dateFormatter.format(report.generatedAt)
                        val searchText = "${report.name} ${projectName}".lowercase()
                        """
                        <a href="${report.htmlFilePath}" class="project-report-item" data-search-text="${escapeHtml(searchText)}">
                            <div class="project-report-info">
                                <span class="project-report-icon">$icon</span>
                                <span class="project-report-name">${escapeHtml(report.name)}</span>
                            </div>
                            <span class="project-report-date">$formattedDate</span>
                        </a>
                        """
                    }.joinToString("\n")}
                </div>
            </div>
            """
        }.joinToString("\n")
    }

    private fun getCategoryIcon(category: ReportCategory): String = when (category) {
        ReportCategory.LEADERBOARD -> "🏆"
        ReportCategory.USER_STATS -> "📊"
        ReportCategory.GAMIFICATION -> "🎮"
        ReportCategory.CROSS_TEAM -> "🌐"
        ReportCategory.LLM_REPORT -> "🤖"
        ReportCategory.OTHER -> "📄"
    }

    private fun getCategoryBadgeClass(category: ReportCategory): String = when (category) {
        ReportCategory.LEADERBOARD -> "badge-leaderboard"
        ReportCategory.USER_STATS -> "badge-user-stats"
        ReportCategory.GAMIFICATION -> "badge-gamification"
        ReportCategory.CROSS_TEAM -> "badge-cross-team"
        ReportCategory.LLM_REPORT -> "badge-llm"
        ReportCategory.OTHER -> "badge-other"
    }

    private fun getCategoryShortName(category: ReportCategory): String = when (category) {
        ReportCategory.LEADERBOARD -> "Leaderboard"
        ReportCategory.USER_STATS -> "Stats"
        ReportCategory.GAMIFICATION -> "Game"
        ReportCategory.CROSS_TEAM -> "Cross"
        ReportCategory.LLM_REPORT -> "AI"
        ReportCategory.OTHER -> "Other"
    }
}
