package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.model.User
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
 * - Average user card
 * - User comparison with overlay rose charts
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

        // Calculate average user
        val avgStats = calculateAverageUser(stats)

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
        .comparison-panel {
            position: fixed;
            top: 0;
            right: -400px;
            width: 400px;
            height: 100vh;
            background: rgba(26, 26, 46, 0.98);
            border-left: 1px solid rgba(255,255,255,0.1);
            padding: 20px;
            transition: right 0.3s ease;
            z-index: 100;
            overflow-y: auto;
        }
        .comparison-panel.open { right: 0; }
        .comparison-header {
            display: flex;
            justify-content: space-between;
            align-items: center;
            margin-bottom: 20px;
        }
        .comparison-title { color: #4fc3f7; font-size: 18px; }
        .close-btn {
            background: none;
            border: none;
            color: #888;
            font-size: 24px;
            cursor: pointer;
        }
        .close-btn:hover { color: #fff; }
        .comparison-chart {
            width: 100%;
            height: 300px;
            margin-bottom: 20px;
        }
        .user-selector {
            display: flex;
            flex-wrap: wrap;
            gap: 8px;
            margin-bottom: 20px;
        }
        .user-chip {
            padding: 6px 12px;
            border-radius: 20px;
            background: rgba(255,255,255,0.1);
            cursor: pointer;
            font-size: 12px;
            transition: all 0.2s;
        }
        .user-chip:hover { background: rgba(255,255,255,0.2); }
        .user-chip.selected { background: #4fc3f7; color: #000; }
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
            cursor: pointer;
        }
        .user-card:hover {
            transform: translateY(-4px);
            box-shadow: 0 10px 40px rgba(79, 195, 247, 0.2);
        }
        .user-card.selected {
            border-color: #4fc3f7;
            box-shadow: 0 0 20px rgba(79, 195, 247, 0.3);
        }
        .avg-card {
            background: linear-gradient(135deg, rgba(79, 195, 247, 0.15) 0%, rgba(124, 77, 255, 0.15) 100%);
            border: 2px solid rgba(79, 195, 247, 0.3);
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
        .user-info .username {
            color: #888;
            font-size: 14px;
            cursor: pointer;
            text-decoration: none;
        }
        .user-info .username:hover {
            color: #4fc3f7;
            text-decoration: underline;
        }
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
            grid-template-columns: repeat(5, 1fr);
            gap: 5px;
            margin-bottom: 15px;
        }
        .metric {
            text-align: center;
            padding: 8px 4px;
            background: rgba(255,255,255,0.03);
            border-radius: 8px;
            cursor: help;
            display: flex;
            flex-direction: column;
            justify-content: space-between;
            min-height: 55px;
        }
        .metric-value { font-size: 14px; font-weight: bold; color: #4fc3f7; flex: 1; display: flex; align-items: center; justify-content: center; }
        .metric-label { font-size: 9px; color: #888; margin-top: auto; }
        .metric.negative .metric-value { color: #ff6b6b; }
        .metric-loc { display: flex; flex-direction: column; gap: 1px; }
        .metric-loc-added { font-size: 11px; font-weight: bold; color: #4caf50; }
        .metric-loc-deleted { font-size: 11px; font-weight: bold; color: #f44336; }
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
        .rose-container { margin-top: 10px; }
        .rose-chart { width: 100%; height: 160px; }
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
        .avg-indicator {
            position: absolute;
            top: -8px;
            right: -8px;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            color: #fff;
            width: 26px;
            height: 26px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 12px;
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
            max-width: 280px;
            line-height: 1.4;
        }
        .compare-btn {
            position: fixed;
            bottom: 20px;
            right: 20px;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            color: #fff;
            border: none;
            padding: 12px 24px;
            border-radius: 30px;
            font-size: 14px;
            font-weight: bold;
            cursor: pointer;
            z-index: 50;
            display: none;
        }
        .compare-btn.visible { display: block; }
    </style>
</head>
<body>
    <h1>$title</h1>
    <p class="subtitle">${displayFormatter.format(startDate)} — ${displayFormatter.format(endDate)} • ${stats.size} разработчиков</p>

    <div class="stats-grid">
        ${generateUserCard(0, avgStats, startDate, endDate, maxActivity, maxScore, dateFormatter, isAverage = true)}
        ${stats.mapIndexed { index, user ->
            generateUserCard(index + 1, user, startDate, endDate, maxActivity, maxScore, dateFormatter)
        }.joinToString("\n")}
    </div>

    <button class="compare-btn" id="compareBtn" onclick="openComparison()">Сравнить выбранных</button>

    <div class="comparison-panel" id="comparisonPanel">
        <div class="comparison-header">
            <div class="comparison-title">Сравнение пользователей</div>
            <button class="close-btn" onclick="closeComparison()">&times;</button>
        </div>
        <div id="comparisonContent"></div>
    </div>

    <script>
        const allStats = ${generateStatsJson(stats)};
        const avgStatsData = ${generateStatsJson(listOf(avgStats))};
        let selectedUsers = new Set();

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

        // ESC key to close comparison panel
        document.addEventListener('keydown', e => {
            if (e.key === 'Escape') {
                closeComparison();
            }
        });

        // User card click for comparison
        document.querySelectorAll('.user-card:not(.avg-card)').forEach(card => {
            card.addEventListener('click', function(e) {
                if (e.target.closest('.username')) return;

                const userId = this.dataset.userId;
                if (selectedUsers.has(userId)) {
                    selectedUsers.delete(userId);
                    this.classList.remove('selected');
                } else {
                    if (selectedUsers.size < 5) {
                        selectedUsers.add(userId);
                        this.classList.add('selected');
                    }
                }
                updateCompareButton();
            });
        });

        function updateCompareButton() {
            const btn = document.getElementById('compareBtn');
            btn.classList.toggle('visible', selectedUsers.size >= 2);
        }

        function openComparison() {
            document.getElementById('comparisonPanel').classList.add('open');
            renderComparison();
        }

        function closeComparison() {
            document.getElementById('comparisonPanel').classList.remove('open');
        }

        function renderComparison() {
            const userIds = Array.from(selectedUsers);
            const users = userIds.map(id => allStats[id]).filter(Boolean);
            // Render comparison chart
            const content = document.getElementById('comparisonContent');
            content.innerHTML = generateComparisonChart(users);
        }

        function generateComparisonChart(users) {
            if (users.length === 0) return '<p>Выберите пользователей для сравнения</p>';

            const colors = ['#4fc3f7', '#ff7043', '#66bb6a', '#ffd700', '#e040fb'];
            const labels = ['MR', 'LOC', 'Threads', 'Approves', 'Quality', 'Speed'];
            const labelColors = ['#4fc3f7', '#7c4dff', '#ff7043', '#66bb6a', '#e040fb', '#ffd700'];

            // Calculate max values for normalization across selected users
            const maxMr = Math.max(...users.map(u => u.mrMerged), 1);
            const maxLoc = Math.max(...users.map(u => u.locTotal), 100);
            const maxThreads = Math.max(...users.map(u => u.threads), 1);
            const maxApproves = Math.max(...users.map(u => u.approves), 1);
            const maxLifetime = 168;

            // Draw background grid (circles and axes)
            let gridCircles = '';
            [30, 60, 90].forEach(r => {
                gridCircles += '<circle cx="150" cy="150" r="' + r + '" fill="none" stroke="rgba(255,255,255,0.1)" stroke-width="1"/>';
            });

            // 6 axes, 60° apart
            let gridAxes = '';
            for (let i = 0; i < 6; i++) {
                const angle = -90 + i * 60;
                const rad = angle * Math.PI / 180;
                const x = 150 + 90 * Math.cos(rad);
                const y = 150 + 90 * Math.sin(rad);
                gridAxes += '<line x1="150" y1="150" x2="' + x.toFixed(1) + '" y2="' + y.toFixed(1) + '" stroke="rgba(255,255,255,0.1)" stroke-width="1"/>';
            }

            // Draw axis labels
            let axisLabels = '';
            for (let i = 0; i < 6; i++) {
                const angle = -90 + i * 60;
                const rad = angle * Math.PI / 180;
                const x = 150 + 115 * Math.cos(rad);
                const y = 150 + 115 * Math.sin(rad);
                axisLabels += '<text x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" text-anchor="middle" fill="' + labelColors[i] + '" font-size="10" font-weight="bold">' + labels[i] + '</text>';
            }

            // Draw each user's polygon
            let polygons = '';
            users.forEach((user, idx) => {
                const mr = Math.min((user.mrMerged / maxMr) * 100, 100);
                const loc = Math.min((user.locTotal / maxLoc) * 100, 100);
                const threads = Math.min((user.threads / maxThreads) * 100, 100);
                const approves = Math.min((user.approves / maxApproves) * 100, 100);
                // Quality: use same formula as server - 100 - (threadsReceived * 30 / locTotal * 100)
                const sensitivity = 30;
                let quality;
                if (user.locTotal > 0) {
                    quality = Math.max(0, Math.min(100, 100 - (user.threadsReceivedOnMr * sensitivity / user.locTotal * 100)));
                } else {
                    quality = user.threadsReceivedOnMr === 0 ? 100 : 0;
                }
                const speed = user.avgMrLifetimeHours > 0
                    ? Math.min(((maxLifetime - Math.min(user.avgMrLifetimeHours, maxLifetime)) / maxLifetime) * 100, 100)
                    : 50;

                const values = [mr, loc, threads, approves, quality, speed];
                const points = values.map((v, i) => {
                    const angle = -90 + i * 60;
                    const rad = angle * Math.PI / 180;
                    const radius = v * 0.9; // 0-90 range
                    const x = 150 + radius * Math.cos(rad);
                    const y = 150 + radius * Math.sin(rad);
                    return (i === 0 ? 'M' : 'L') + x.toFixed(1) + ',' + y.toFixed(1);
                }).join(' ') + ' Z';

                polygons += '<path d="' + points + '" fill="' + colors[idx] + '33" stroke="' + colors[idx] + '" stroke-width="2"/>';
            });

            // Legend with user names and values
            const legendHtml = '<div style="margin-top:15px;display:flex;flex-wrap:wrap;gap:8px;justify-content:center;">' +
                users.map((u, idx) => {
                    const lifetime = u.avgMrLifetimeHours > 0 ? (u.avgMrLifetimeHours < 24 ? u.avgMrLifetimeHours + 'h' : Math.floor(u.avgMrLifetimeHours/24) + 'd') : 'n/a';
                    const sensitivity = 30;
                    let qualityPct;
                    if (u.locTotal > 0) {
                        qualityPct = Math.max(0, Math.min(100, 100 - (u.threadsReceivedOnMr * sensitivity / u.locTotal * 100))).toFixed(1);
                    } else {
                        qualityPct = u.threadsReceivedOnMr === 0 ? '100.0' : '0.0';
                    }
                    return '<div style="background:' + colors[idx] + '33;border-left:3px solid ' + colors[idx] + ';padding:8px 12px;border-radius:6px;font-size:11px;">' +
                        '<div style="font-weight:bold;margin-bottom:4px;">' + u.name + '</div>' +
                        '<div style="color:#888;">MR: ' + u.mrMerged + ' | LOC: ' + u.locTotal + '</div>' +
                        '<div style="color:#888;">Threads: ' + u.threads + ' | Approves: ' + u.approves + '</div>' +
                        '<div style="color:#888;">Quality: ' + qualityPct + '% | Speed: ' + lifetime + '</div>' +
                        '<div style="color:#888;">Score: ' + u.score + '</div>' +
                        '</div>';
                }).join('') + '</div>';

            return '<svg class="comparison-chart" viewBox="0 0 300 320" style="background:rgba(0,0,0,0.2);border-radius:12px;">' +
                gridCircles + gridAxes + polygons + axisLabels +
                '</svg>' + legendHtml;
        }
    </script>
</body>
</html>
""".trimIndent()
    }

    private fun calculateAverageUser(stats: Collection<GetFullUserStats.UserFullStats>): GetFullUserStats.UserFullStats {
        if (stats.isEmpty()) {
            return createEmptyStats()
        }

        val count = stats.size.toLong()
        return GetFullUserStats.UserFullStats(
            user = User(
                id = -1,
                username = "average",
                name = "Средний пользователь",
                state = "active",
                avatarUrl = "",
                webUrl = ""
            ),
            mrOpened = stats.sumOf { it.mrOpened } / count,
            mrMerged = stats.sumOf { it.mrMerged } / count,
            mrClosed = stats.sumOf { it.mrClosed } / count,
            threads = stats.sumOf { it.threads } / count,
            threadsOnOthersMr = stats.sumOf { it.threadsOnOthersMr } / count,
            threadsReceivedOnMr = stats.sumOf { it.threadsReceivedOnMr } / count,
            comments = stats.sumOf { it.comments } / count,
            approves = stats.sumOf { it.approves } / count,
            avgMrLifetimeHours = if (stats.any { it.avgMrLifetimeHours > 0 }) {
                stats.filter { it.avgMrLifetimeHours > 0 }.map { it.avgMrLifetimeHours }.average().toLong()
            } else 0L,
            filesChanged = stats.sumOf { it.filesChanged } / count,
            locAdded = stats.sumOf { it.locAdded } / count,
            locDeleted = stats.sumOf { it.locDeleted } / count,
            dailyActivity = emptyMap()
        )
    }

    private fun createEmptyStats(): GetFullUserStats.UserFullStats {
        return GetFullUserStats.UserFullStats(
            user = User(id = -1, username = "average", name = "Средний пользователь", state = "active", avatarUrl = "", webUrl = ""),
            mrOpened = 0, mrMerged = 0, mrClosed = 0,
            threads = 0, threadsOnOthersMr = 0, threadsReceivedOnMr = 0,
            comments = 0, approves = 0,
            avgMrLifetimeHours = 0, filesChanged = 0,
            locAdded = 0, locDeleted = 0,
            dailyActivity = emptyMap()
        )
    }

    private fun generateStatsJson(stats: Collection<GetFullUserStats.UserFullStats>): String {
        return "{" + stats.joinToString(",") { s ->
            """"${s.user.id}":{"id":${s.user.id},"name":"${escapeJs(s.user.name)}","username":"${escapeJs(s.user.username)}","webUrl":"${escapeJs(s.user.webUrl)}","mrOpened":${s.mrOpened},"mrMerged":${s.mrMerged},"mrClosed":${s.mrClosed},"threads":${s.threads},"threadsOnOthersMr":${s.threadsOnOthersMr},"threadsReceivedOnMr":${s.threadsReceivedOnMr},"comments":${s.comments},"approves":${s.approves},"avgMrLifetimeHours":${s.avgMrLifetimeHours},"filesChanged":${s.filesChanged},"locAdded":${s.locAdded},"locDeleted":${s.locDeleted},"locTotal":${s.locTotal},"score":${s.score}}"""
        } + "}"
    }

    private fun escapeJs(text: String): String {
        return text
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("'", "\\'")
            .replace("\n", "\\n")
    }

    private fun generateUserCard(
        position: Int,
        stats: GetFullUserStats.UserFullStats,
        startDate: LocalDate,
        endDate: LocalDate,
        maxActivity: Int,
        maxScore: Long,
        dateFormatter: DateTimeFormatter,
        isAverage: Boolean = false
    ): String {
        val initials = stats.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        val avatarHtml = if (isAverage) initials else generateAvatarHtml(stats.user.avatarUrl, initials)

        val lifetimeDisplay = formatLifetime(stats.avgMrLifetimeHours)
        val lifetimeTooltip = if (stats.avgMrLifetimeHours > 0) {
            "Среднее время жизни MR\n${stats.avgMrLifetimeHours} часов\n${String.format(Locale.US, "%.2f", stats.avgMrLifetimeHours / 24.0)} дней"
        } else {
            "Среднее время жизни MR\nНет вмёрженных MR за период"
        }

        // Quality: ratio of LOC to threads received (higher = better code quality)
        // threadsReceivedOnMr / locTotal ratio, inverted so lower is better
        val qualityScore = if (stats.locTotal > 0) {
            val ratio = stats.threadsReceivedOnMr.toDouble() / stats.locTotal.toDouble()
            (1.0 - ratio.coerceIn(0.0, 1.0)) * 100.0
        } else if (stats.threadsReceivedOnMr == 0L) {
            100.0
        } else {
            0.0
        }

        val penaltyDetail = calculatePenaltyDetail(stats)

        return """
        <div class="user-card ${if (isAverage) "avg-card" else ""}" data-user-id="${stats.user.id}">
            ${if (isAverage) """<div class="avg-indicator">AVG</div>"""
              else if (position in 1..3) """<div class="top-indicator">$position</div>"""
              else ""}
            <div class="user-header">
                <div class="user-avatar">$avatarHtml</div>
                <div class="user-info">
                    <h3>${escapeHtml(stats.user.name)}</h3>
                    ${if (stats.user.webUrl.isNotBlank())
                        """<a class="username" href="${escapeHtml(stats.user.webUrl)}" target="_blank">@${escapeHtml(stats.user.username)}</a>"""
                      else
                        """<div class="username">@${escapeHtml(stats.user.username)}</div>"""
                    }
                </div>
                <div class="score-badge" data-tooltip="Расчёт Score\nВмёржено: ${stats.mrMerged}\nТреды: ${stats.threads}\nАппрувы: ${stats.approves}\n${penaltyDetail}\nКачество: ${String.format(Locale.US, "%.1f", qualityScore)}">${stats.score}</div>
            </div>

            <div class="metrics">
                <div class="metric" data-tooltip="Открытые MR\nMerge requests созданные,\nно ещё не вмёрженные">
                    <div class="metric-value">${stats.mrOpened}</div>
                    <div class="metric-label">Открыто</div>
                </div>
                <div class="metric" data-tooltip="Вмёрженные MR\nУспешно вмёрженные\nв целевую ветку">
                    <div class="metric-value">${stats.mrMerged}</div>
                    <div class="metric-label">Вмёржено</div>
                </div>
                <div class="metric" data-tooltip="Закрытые MR\nЗакрыты без вмёрживания">
                    <div class="metric-value">${stats.mrClosed}</div>
                    <div class="metric-label">Закрыто</div>
                </div>
                <div class="metric" data-tooltip="Треды созданы\nДискуссии начатые\nна merge requests">
                    <div class="metric-value">${stats.threads}</div>
                    <div class="metric-label">Треды</div>
                </div>
                <div class="metric" data-tooltip="Аппрувы\nАппрувы (учитываются только если\nесть треды в MR или MR ≤50 файлов)">
                    <div class="metric-value">${stats.approves}</div>
                    <div class="metric-label">Аппрувы</div>
                </div>
            </div>
            <div class="metrics">
                <div class="metric" data-tooltip="Файлы изменены\nКоличество изменённых файлов\nво всех вмёрженных MR">
                    <div class="metric-value">${stats.filesChanged}</div>
                    <div class="metric-label">Файлы</div>
                </div>
                <div class="metric" data-tooltip="Строки кода\nДобавлено: ${stats.locAdded}\nУдалено: ${stats.locDeleted}\nВсего: ${stats.locTotal}">
                    <div class="metric-loc">
                        <div class="metric-loc-added">+${stats.locAdded}</div>
                        <div class="metric-loc-deleted">-${stats.locDeleted}</div>
                    </div>
                    <div class="metric-label">LOC</div>
                </div>
                <div class="metric ${if (stats.threadsReceivedOnMr > 0) "negative" else ""}" data-tooltip="Треды на ваших MR\nТреды от других на ваших MR\nМеньше = лучше (качество кода)">
                    <div class="metric-value">${stats.threadsReceivedOnMr}</div>
                    <div class="metric-label">Получено</div>
                </div>
                <div class="metric" data-tooltip="$lifetimeTooltip">
                    <div class="metric-value">${lifetimeDisplay}</div>
                    <div class="metric-label">Ср. жизнь</div>
                </div>
                <div class="metric" data-tooltip="Оценка качества\n${String.format(Locale.US, "%.1f", qualityScore)}\nНа основе соотношения тредов/LOC">
                    <div class="metric-value">${String.format(Locale.US, "%.1f", qualityScore)}</div>
                    <div class="metric-label">Качество</div>
                </div>
            </div>

            <div class="calendar-container">
                <div class="calendar-title">Календарь активности</div>
                ${generateCalendar(startDate, endDate, stats.dailyActivity, maxActivity, dateFormatter)}
            </div>

            <div class="rose-container">
                ${generateRoseChart(stats, maxScore, qualityScore)}
            </div>
        </div>
    """.trimIndent()
    }

    private fun calculatePenaltyDetail(stats: GetFullUserStats.UserFullStats): String {
        return if (stats.avgMrLifetimeHours > 48) {
            val penalty = (stats.avgMrLifetimeHours - 48) / 24
            "Штраф за время: -$penalty (>${stats.avgMrLifetimeHours}ч в среднем)"
        } else {
            "Штраф за время: 0 (≤48ч в среднем)"
        }
    }

    private fun formatLifetime(hours: Long): String {
        return if (hours <= 0) {
            "н/д"
        } else if (hours < 24) {
            "${hours}ч"
        } else {
            val days = hours / 24
            val remainingHours = hours % 24
            if (remainingHours > 0) {
                "${days}д ${remainingHours}ч"
            } else {
                "${days}д"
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

    private fun generateCalendar(
        startDate: LocalDate,
        endDate: LocalDate,
        activity: Map<LocalDate, Int>,
        maxActivity: Int,
        dateFormatter: DateTimeFormatter
    ): String {
        val weekdayLabels = (1..7).map { dayOfWeek ->
            val label = when (dayOfWeek) {
                1 -> "Пн"
                3 -> "Ср"
                5 -> "Пт"
                else -> ""
            }
            """<div class="weekday-label">$label</div>"""
        }.joinToString("\n")

        var current = startDate
        while (current.dayOfWeek.value != 1) {
            current = current.minusDays(1)
        }
        val startAligned = current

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
            val tooltip = if (count > 0) "${dateFormatter.format(date)}: $count активностей" else ""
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

    private fun generateRoseChart(stats: GetFullUserStats.UserFullStats, maxScore: Long, qualityScore: Double): String {
        if (stats.mrTotal == 0L && stats.threads == 0L && stats.approves == 0L) {
            return """<div style="text-align:center;color:#888;padding:40px;">Нет активности</div>"""
        }

        val maxLoc = 5000L

        // 6 axes: MR, LOC, Threads, Approves, Quality, Speed
        val mrNorm = (stats.mrMerged.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        val locNorm = (stats.locTotal.toFloat() / maxLoc * 100).coerceIn(0f, 100f)
        val threadsNorm = (stats.threads.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        val approvesNorm = (stats.approves.toFloat() / maxScore.coerceAtLeast(1) * 100).coerceIn(0f, 100f)
        // Quality: based on threadsReceivedOnMr / locTotal ratio (higher = better)
        val qualityNorm = qualityScore.toFloat().coerceIn(0f, 100f)
        // Speed: lower lifetime is better
        val maxLifetime = 168L
        val speedNorm = if (stats.avgMrLifetimeHours > 0) {
            ((maxLifetime - stats.avgMrLifetimeHours.coerceAtMost(maxLifetime)).toFloat() / maxLifetime * 100).coerceIn(0f, 100f)
        } else 50f

        val values = listOf(mrNorm, locNorm, threadsNorm, approvesNorm, qualityNorm, speedNorm)
        val labels = listOf("MR", "LOC", "Threads", "Approves", "Quality", "Speed")
        val colors = listOf("#4fc3f7", "#7c4dff", "#ff7043", "#66bb6a", "#e040fb", "#ffd700")

        // 6 axes, 60° apart - center at 100,100 with viewBox 200x200 to fit labels
        val center = 100f
        val chartRadius = 65f
        val labelRadius = 85f

        val points = values.mapIndexed { index, value ->
            val angle = -90 + index * 60
            polarToCartesian(angle, value * 0.6f + chartRadius * 0.25f)
        }

        val pathPoints = points.map { (x, y) -> "$x,$y" }
        val pathData = "M${pathPoints[0]} L${pathPoints[1]} L${pathPoints[2]} L${pathPoints[3]} L${pathPoints[4]} L${pathPoints[5]} Z"

        val axes = (0..5).map { i ->
            val angle = -90 + i * 60
            val end = polarToCartesian(angle, chartRadius)
            """<line x1="$center" y1="$center" x2="${end.first + center}" y2="${end.second + center}" stroke="rgba(255,255,255,0.1)" stroke-width="1"/>"""
        }.joinToString("\n")

        val circles = listOf(22, 44, 65).map { r ->
            """<circle cx="$center" cy="$center" r="$r" fill="none" stroke="rgba(255,255,255,0.05)" stroke-width="1"/>"""
        }.joinToString("\n")

        // Axis labels with values - positioned outside the chart
        val labelsHtml = (0..5).map { i ->
            val angle = -90 + i * 60
            val pos = polarToCartesian(angle, labelRadius)
            val value = values[i].toInt()
            """<text x="${pos.first + center}" y="${pos.second + center}" text-anchor="middle" fill="${colors[i]}" font-size="9" font-weight="bold">${labels[i]}: $value</text>"""
        }.joinToString("\n")

        val lifetimeDisplay = formatLifetime(stats.avgMrLifetimeHours)
        val legendTooltips = listOf(
            "Вмёрженные MR: ${stats.mrMerged}\nУспешно вмёрженные реквесты",
            "Строки кода: ${stats.locTotal}\nДобавлено: ${stats.locAdded}, Удалено: ${stats.locDeleted}",
            "Треды: ${stats.threads}\nНачатые дискуссии",
            "Аппрувы: ${stats.approves}\nАппрувы (с условиями)",
            "Качество: ${String.format(Locale.US, "%.1f", qualityScore)}%\nТредов получено: ${stats.threadsReceivedOnMr} на ${stats.locTotal} LOC",
            "Скорость: $lifetimeDisplay\nСреднее время жизни MR (${if (stats.avgMrLifetimeHours > 0) "${stats.avgMrLifetimeHours}ч" else "нет данных"})"
        )

        return """
        <svg class="rose-chart" viewBox="0 0 200 200">
            $circles
            $axes
            <path d="$pathData" transform="translate($center,$center)"
                  fill="rgba(79, 195, 247, 0.25)" stroke="#4fc3f7" stroke-width="2"/>
            ${points.mapIndexed { i, p ->
                """<circle cx="${p.first + center}" cy="${p.second + center}" r="4" fill="${colors[i]}"/>"""
            }.joinToString("\n")}
            $labelsHtml
        </svg>
        <div class="legend">
            <div class="legend-item" data-tooltip="${legendTooltips[0]}"><div class="legend-color" style="background:#4fc3f7"></div>MR (${stats.mrMerged})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[1]}"><div class="legend-color" style="background:#7c4dff"></div>LOC (${stats.locTotal})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[2]}"><div class="legend-color" style="background:#ff7043"></div>Threads (${stats.threads})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[3]}"><div class="legend-color" style="background:#66bb6a"></div>Approves (${stats.approves})</div>
            <div class="legend-item" data-tooltip="${legendTooltips[4]}"><div class="legend-color" style="background:#e040fb"></div>Quality (${String.format(Locale.US, "%.1f", qualityScore)}%)</div>
            <div class="legend-item" data-tooltip="${legendTooltips[5]}"><div class="legend-color" style="background:#ffd700"></div>Speed ($lifetimeDisplay)</div>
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
