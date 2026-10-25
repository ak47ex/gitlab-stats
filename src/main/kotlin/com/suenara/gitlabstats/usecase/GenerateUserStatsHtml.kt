package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.model.IntervalWindow
import com.suenara.gitlabstats.model.ReportIntervals
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.usecase.html.AvatarHtml.generateAvatarHtml
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeHtml
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeJsonForInlineScript
import com.suenara.gitlabstats.usecase.html.IntervalTabData
import com.suenara.gitlabstats.usecase.html.IntervalTabsHtml
import com.suenara.gitlabstats.usecase.html.ReportScripts
import com.suenara.gitlabstats.usecase.html.ReportStyles
import com.suenara.gitlabstats.util.ZoneClassifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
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

    private val json = JsonFactory()

    suspend operator fun invoke(
        fileName: String,
        statsByInterval: List<Pair<IntervalWindow, Collection<GetFullUserStats.UserFullStats>>>,
        title: String = "GitLab Statistics",
        zoneNames: List<String> = ZoneClassifier.DEFAULT_ZONE_NAMES,
        zoneMultipliers: List<Double> = ZoneClassifier.DEFAULT_MEDIAN_MULTIPLIERS
    ) {
        val html = generateHtml(title, statsByInterval, zoneNames, zoneMultipliers)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)

        // Output artifact for this report's own inline JS (see buildStatsJson usage
        // below), not a source for further calculations - see plan warm-yawning-kazoo.md,
        // priority 1.3 / 2.2. Keyed by interval id: { "week": {userId: dto}, ... }.
        val jsonFile = File("reports/$fileName.json")
        jsonFile.writeText(buildStatsJson(statsByInterval))
    }

    private fun generateHtml(
        title: String,
        statsByInterval: List<Pair<IntervalWindow, Collection<GetFullUserStats.UserFullStats>>>,
        zoneNames: List<String>,
        zoneMultipliers: List<Double>
    ): String {
        val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

        // Default active tab: the "month" window (retro reports carry a single CUSTOM one).
        val defaultEntry = ReportIntervals.defaultSlice(statsByInterval) { it.first }
        val defaultWindow = defaultEntry.first
        val windows = statsByInterval.map { it.first }

        val tabsHtml = IntervalTabsHtml.generateIntervalTabs(
            windows = windows,
            defaultId = defaultWindow.interval.id
        )

        // Each interval renders its own card grid: average card, zones and calendars are
        // computed per window (stats come from a separate GetFullUserStats call per window).
        val sliceContainers = statsByInterval.joinToString("\n") { (window, stats) ->
            val statsList = stats.toList()
            // Zones are cut relative to the team median score - the list is already sorted
            // by score (see GetFullUserStats), so zone-by-index aligns with zone-by-score.
            val zones = ZoneClassifier.classify(statsList.map { it.score.toDouble() }, zoneNames, zoneMultipliers)
            val avgStats = calculateAverageUser(stats)
            val maxActivity = stats.maxOfOrNull { it.dailyActivity.values.maxOrNull() ?: 0 } ?: 1
            val maxScore = stats.maxOfOrNull { it.score }.takeIf { it != null && it > 0 } ?: 1L
            val hiddenStyle = if (window == defaultWindow) "" else """ style="display:none;""""
            """
            <div class="stats-grid" data-interval="${window.interval.id}"$hiddenStyle>
                ${generateUserCard(0, avgStats, window.start, window.end, maxActivity, maxScore, dateFormatter, isAverage = true)}
                ${statsList.mapIndexed { index, user ->
                    generateUserCard(index + 1, user, window.start, window.end, maxActivity, maxScore, dateFormatter, zone = zones[index])
                }.joinToString("\n")}
            </div>
            """
        }

        fun subtitleFor(window: IntervalWindow, stats: Collection<GetFullUserStats.UserFullStats>): String =
            "${displayFormatter.format(window.start)} — ${displayFormatter.format(window.end)} • ${stats.size} разработчиков"

        val defaultStats = defaultEntry.second
        // Serialized via the shared builder (IntervalTabsHtml.intervalDataJs) - see its
        // doc comment for why a hand-built JS object literal is not allowed.
        val intervalDataJs = IntervalTabsHtml.intervalDataJs(
            statsByInterval.associate { (window, stats) ->
                window.interval.id to IntervalTabData(
                    text = mapOf("subtitle" to subtitleFor(window, stats))
                )
            }
        )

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
            ${ReportStyles.BODY_SOFT_CSS}
            padding: 20px;
        }
        ${ReportStyles.BACK_LINK_CSS}
        h1 { text-align: center; margin-bottom: 10px; color: #4fc3f7; }
        .subtitle { text-align: center; color: #888; margin-bottom: 30px; }

        /* Interval tabs */
        ${ReportStyles.TABS_CSS}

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
        ${ReportStyles.avatarImgCss(".user-avatar")}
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
        .zone-label {
            color: #999;
            font-size: 12px;
            margin-top: 2px;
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
        .calendar-main {
            flex: 1;
            /* The full report range does not fit into a fixed-width card - scroll
               instead of clipping columns off the end (was overflow: hidden). */
            overflow-x: auto;
            overflow-y: hidden;
        }
        .calendar-grid {
            display: grid;
            grid-auto-columns: 14px;
            grid-template-rows: repeat(7, 14px);
            grid-auto-flow: column;
            gap: 2px;
            width: max-content;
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
        ${ReportStyles.TOOLTIP_BASE_CSS}
            max-width: 280px;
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
    <a href="index.html" class="back-link">← На главную</a>
    <h1>$title</h1>
    <p class="subtitle" data-interval-text="subtitle">${subtitleFor(defaultWindow, defaultStats)}</p>

    $tabsHtml

    $sliceContainers

    <button class="compare-btn" id="compareBtn" onclick="openComparison()">Сравнить выбранных</button>

    <div class="comparison-panel" id="comparisonPanel">
        <div class="comparison-header">
            <div class="comparison-title">Сравнение пользователей</div>
            <button class="close-btn" onclick="closeComparison()">&times;</button>
        </div>
        <div id="comparisonContent"></div>
    </div>

    <script>
        const intervalData = $intervalDataJs;

        // Stats per interval, keyed userId -> dto; the comparison panel reads the
        // ACTIVE interval's map (activeStats), so compared users always come from the
        // same window the viewer is looking at.
        const intervalStats = ${escapeJsonForInlineScript(buildStatsJson(statsByInterval))};
        let activeStats = intervalStats["${defaultWindow.interval.id}"] || {};
        let selectedUsers = new Set();

        ${ReportScripts.ESCAPE_HTML_JS}
        ${ReportScripts.AVATAR_FALLBACK_JS}
        ${ReportScripts.TOOLTIP_HANDLER_JS}
        ${ReportScripts.INTERVAL_TABS_JS}

        // Interval switch also repoints the comparison data source and drops the
        // selection made in the previous interval - its cards are not visible anymore.
        const baseShowInterval = showInterval;
        showInterval = function(id) {
            baseShowInterval(id);
            activeStats = intervalStats[id] || {};
            clearSelection();
        };

        // ESC key closes the comparison panel and clears the selection in the list -
        // otherwise selectedUsers stays populated and cards keep the "selected" class
        // after the panel is gone, so the highlight is stuck with nothing open to explain it.
        document.addEventListener('keydown', e => {
            if (e.key === 'Escape') {
                clearSelection();
            }
        });

        function clearSelection() {
            closeComparison();
            selectedUsers.clear();
            document.querySelectorAll('.user-card.selected').forEach(card => card.classList.remove('selected'));
            updateCompareButton();
        }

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
            const users = userIds.map(id => activeStats[id]).filter(Boolean);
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
                // Quality comes precomputed from the server - do not recompute the formula here.
                const quality = Math.max(0, Math.min(100, user.qualityScore));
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
                    // Quality comes precomputed from the server - do not recompute the formula here.
                    const qualityPct = Math.max(0, Math.min(100, u.qualityScore)).toFixed(1);
                    return '<div style="background:' + colors[idx] + '33;border-left:3px solid ' + colors[idx] + ';padding:8px 12px;border-radius:6px;font-size:11px;">' +
                        '<div style="font-weight:bold;margin-bottom:4px;">' + escapeHtmlJs(u.name) + '</div>' +
                        '<div style="color:#888;">MR: ' + u.mrMerged + ' | LOC: ' + u.locTotal + '</div>' +
                        '<div style="color:#888;">Threads: ' + u.threads + ' | Approves: ' + u.approves + '</div>' +
                        '<div style="color:#888;">Quality: ' + qualityPct + '% | Speed: ' + lifetime + '</div>' +
                        '<div style="color:#888;">Score: ' + u.score + '</div>' +
                        '</div>';
                }).join('') + '</div>';

            return '<svg class="comparison-chart" viewBox="0 0 300 320" style="background:rgba(0,0,0,0.2);border-radius:12px;">' +
                gridCircles + gridAxes + polygons + axisLabels +
                '</svg>' + legendHtml + generateComparisonTable(users, colors);
        }

        // Side-by-side metric table: the radar shows shape, this shows exact numbers and
        // who is ahead on each metric - the radar alone hides ties and small differences.
        function generateComparisonTable(users, colors) {
            // [label, getValue, higherIsBetter]
            const rows = [
                ['MR открыто', u => u.mrOpened, true],
                ['MR вмёржено', u => u.mrMerged, true],
                ['LOC', u => u.locTotal, null],
                ['Треды', u => u.threads, true],
                ['Треды получено', u => u.threadsReceivedOnMr, false],
                ['Аппрувы', u => u.approves, true],
                ['Качество', u => Math.round(Math.max(0, Math.min(100, u.qualityScore)) * 10) / 10, true],
                ['Ср. жизнь MR, ч', u => u.avgMrLifetimeHours, false],
                ['Score', u => u.score, true]
            ];

            let headerCells = users.map((u, idx) =>
                '<th style="color:' + colors[idx] + ';text-align:right;padding:4px 8px;font-weight:bold;white-space:nowrap;">' + escapeHtmlJs(u.name) + '</th>'
            ).join('');

            let bodyRows = rows.map(([label, getValue, higherIsBetter]) => {
                const values = users.map(getValue);
                const best = higherIsBetter === null
                    ? null
                    : (higherIsBetter ? Math.max(...values) : Math.min(...values));

                const cells = values.map(v => {
                    const isBest = best !== null && v === best && users.length > 1;
                    const style = isBest
                        ? 'text-align:right;padding:4px 8px;font-weight:bold;color:#66bb6a;'
                        : 'text-align:right;padding:4px 8px;color:#ccc;';
                    return '<td style="' + style + '">' + v + (isBest ? ' ★' : '') + '</td>';
                }).join('');

                return '<tr><td style="padding:4px 8px;color:#888;white-space:nowrap;">' + label + '</td>' + cells + '</tr>';
            }).join('');

            return '<div style="margin-top:15px;overflow-x:auto;">' +
                '<table style="width:100%;border-collapse:collapse;font-size:11px;">' +
                '<thead><tr><th></th>' + headerCells + '</tr></thead>' +
                '<tbody>' + bodyRows + '</tbody>' +
                '</table></div>';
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

    /** Serializes per-interval stats into a plain JSON string, keyed interval id -> userId -> dto. */
    private fun buildStatsJson(statsByInterval: List<Pair<IntervalWindow, Collection<GetFullUserStats.UserFullStats>>>): String {
        val byInterval = statsByInterval.associate { (window, stats) ->
            window.interval.id to stats.associate { it.user.id.toString() to it.toJsonDto() }
        }
        return json.encodeToString(byInterval)
    }

    @Serializable
    private data class UserStatsJsonDto(
        val id: Long,
        val name: String,
        val username: String,
        val webUrl: String,
        val mrOpened: Long,
        val mrMerged: Long,
        val mrClosed: Long,
        val threads: Long,
        val threadsOnOthersMr: Long,
        val threadsReceivedOnMr: Long,
        val comments: Long,
        val approves: Long,
        val avgMrLifetimeHours: Long,
        val filesChanged: Long,
        val locAdded: Long,
        val locDeleted: Long,
        val locTotal: Long,
        val qualityScore: Double,
        val score: Long
    )

    private fun GetFullUserStats.UserFullStats.toJsonDto(): UserStatsJsonDto = UserStatsJsonDto(
        id = user.id,
        name = user.name,
        username = user.username,
        webUrl = user.webUrl,
        mrOpened = mrOpened,
        mrMerged = mrMerged,
        mrClosed = mrClosed,
        threads = threads,
        threadsOnOthersMr = threadsOnOthersMr,
        threadsReceivedOnMr = threadsReceivedOnMr,
        comments = comments,
        approves = approves,
        avgMrLifetimeHours = avgMrLifetimeHours,
        filesChanged = filesChanged,
        locAdded = locAdded,
        locDeleted = locDeleted,
        locTotal = locTotal,
        qualityScore = qualityScore,
        score = score
    )

    private fun generateUserCard(
        position: Int,
        stats: GetFullUserStats.UserFullStats,
        startDate: LocalDate,
        endDate: LocalDate,
        maxActivity: Int,
        maxScore: Long,
        dateFormatter: DateTimeFormatter,
        isAverage: Boolean = false,
        zone: String? = null
    ): String {
        val initials = stats.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        // The average card bypasses AvatarHtml, so its initials take the same escapeHtml
        // path AvatarHtml applies internally - protection by value, not by source.
        val avatarHtml = if (isAverage) escapeHtml(initials) else generateAvatarHtml(stats.user.avatarUrl, initials)

        val lifetimeDisplay = formatLifetime(stats.avgMrLifetimeHours)
        val lifetimeTooltip = if (stats.avgMrLifetimeHours > 0) {
            "Среднее время жизни MR\n${stats.avgMrLifetimeHours} часов\n${String.format(Locale.US, "%.2f", stats.avgMrLifetimeHours / 24.0)} дней"
        } else {
            "Среднее время жизни MR\nНет вмёрженных MR за период"
        }

        // Quality score is computed once in UserFullStats - reuse it here, don't recompute.
        val qualityScore = stats.qualityScore
        val maxStreak = com.suenara.gitlabstats.util.StreakCalculator.calculateMaxStreak(stats.dailyActivity)

        // Transparency without formulas: show which values feed the score, not the arithmetic.
        val scoreBreakdownTooltip = "Из чего складывается Score\\n" +
            "Вмёржено MR: ${stats.mrMerged}\\n" +
            "Тредов поставлено: ${stats.threads}\\n" +
            "Тредов получено: ${stats.threadsReceivedOnMr}\\n" +
            "Аппрувы: ${stats.approves}\\n" +
            "Комментарии: ${stats.comments}\\n" +
            "Макс. streak: $maxStreak дней\\n" +
            "Качество: ${String.format(Locale.US, "%.1f", qualityScore)}\\n" +
            "Ср. время жизни MR: ${formatLifetime(stats.avgMrLifetimeHours)}"

        val positionZoneLabel = if (!isAverage && zone != null) "$position-й · ${escapeHtml(zone)}" else null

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
                    ${if (positionZoneLabel != null) """<div class="zone-label">$positionZoneLabel</div>""" else ""}
                </div>
                <div class="score-badge" data-tooltip="$scoreBreakdownTooltip">${stats.score}</div>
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
                <div class="metric" data-tooltip="Оценка качества\n${String.format(Locale.US, "%.1f", qualityScore)}\nТредов получено на ваших MR: ${stats.threadsReceivedOnMr} на ${stats.mrMerged} вмёрженных MR">
                    <div class="metric-value">${String.format(Locale.US, "%.1f", qualityScore)}</div>
                    <div class="metric-label">Качество</div>
                </div>
            </div>

            <div class="calendar-container">
                <div class="calendar-title">Календарь активности</div>
                ${generateCalendar(startDate, endDate, stats.dailyActivity, stats.dailyActivityByType, maxActivity, dateFormatter)}
            </div>

            <div class="rose-container">
                ${generateRoseChart(stats, maxScore, qualityScore)}
            </div>
        </div>
    """.trimIndent()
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

    private fun generateCalendar(
        startDate: LocalDate,
        endDate: LocalDate,
        activity: Map<LocalDate, Int>,
        activityByType: Map<LocalDate, Map<ActivityType, Int>>,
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
            val tooltip = if (count > 0) {
                val breakdown = activityByType[date]
                    ?.entries
                    // Only real events, or the breakdown would not add up to the count in the
                    // tooltip header: the other ActivityType values are extra labels on those same
                    // events (a thread on someone else's MR is also a COMMENT), kept for quest
                    // windows. See ActivityType.countsTowardDailyTotal.
                    ?.filter { it.key.countsTowardDailyTotal }
                    // Enum order breaks count ties, otherwise a day with one merge and one
                    // open renders in a different order on every run (same class of bug as
                    // td-010) and the output stops being comparable.
                    ?.sortedWith(compareByDescending<Map.Entry<ActivityType, Int>> { it.value }.thenBy { it.key.ordinal })
                    ?.joinToString("\\n") { (type, typeCount) -> "${activityTypeLabel(type)}: $typeCount" }
                    .orEmpty()
                if (breakdown.isNotEmpty()) {
                    "${dateFormatter.format(date)}: $count активностей\\n$breakdown"
                } else {
                    "${dateFormatter.format(date)}: $count активностей"
                }
            } else ""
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

    private fun activityTypeLabel(type: ActivityType): String = when (type) {
        ActivityType.THREAD_CREATED -> "Тредов создано"
        ActivityType.MR_OPENED -> "MR открыто"
        ActivityType.MR_MERGED -> "MR вмёржено"
        // Added for quest periodicity (CalculateQuests.kt) - not surfaced anywhere else yet,
        // but the calendar tooltip enumerates all ActivityType values, so it must stay exhaustive.
        ActivityType.THREADS_ON_OTHERS_MR -> "Тредов на чужих MR"
        ActivityType.THREADS_RECEIVED -> "Тредов получено"
        ActivityType.APPROVE -> "Аппрувов"
        ActivityType.COMMENT -> "Комментариев"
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
        // Quality: threads received per merged MR (higher = better, precomputed on the server)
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
            "Качество: ${String.format(Locale.US, "%.1f", qualityScore)}%\nТредов получено: ${stats.threadsReceivedOnMr} на ${stats.mrMerged} вмёрженных MR",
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
}
