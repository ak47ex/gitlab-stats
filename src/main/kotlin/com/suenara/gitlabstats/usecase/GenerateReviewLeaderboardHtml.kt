package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.JsonFactory
import com.suenara.gitlabstats.model.Badge
import com.suenara.gitlabstats.model.BadgeWithLevel
import com.suenara.gitlabstats.model.ReviewLeaderboardEntry
import com.suenara.gitlabstats.model.ReviewLeaderboardResult
import com.suenara.gitlabstats.model.User
import com.suenara.gitlabstats.usecase.html.AvatarHtml.generateAvatarHtml
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeHtml
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeJsonForInlineScript
import com.suenara.gitlabstats.usecase.html.HtmlFormatting.formatDuration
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
 * Generates an interactive HTML5 leaderboard page for review statistics.
 * Russian localization.
 */
class GenerateReviewLeaderboardHtml {

    private val json = JsonFactory()

    /**
     * Per-interval payload for the shared interval-switching script
     * (see [ReportScripts.INTERVAL_TABS_JS]): `text` values are assigned via
     * textContent, `html` values (pre-rendered page markup) via innerHTML.
     */
    @Serializable
    private data class IntervalTabData(
        val text: Map<String, String>,
        val html: Map<String, String>
    )

    suspend operator fun invoke(
        fileName: String,
        result: ReviewLeaderboardResult,
        title: String = "Лидерборд ревью",
        zoneNames: List<String> = ZoneClassifier.DEFAULT_ZONE_NAMES,
        zoneMultipliers: List<Double> = ZoneClassifier.DEFAULT_MEDIAN_MULTIPLIERS
    ) {
        val html = generateHtml(title, result, zoneNames, zoneMultipliers)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)
    }

    private fun generateHtml(
        title: String,
        result: ReviewLeaderboardResult,
        zoneNames: List<String>,
        zoneMultipliers: List<Double>
    ): String {
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

        // Default active tab: the "month" window (retro reports carry a single CUSTOM one).
        val defaultWindow = ReportIntervals.defaultWindow(result.slices.map { it.window })
        val defaultSlice = result.slices.first { it.window === defaultWindow }
        val defaultId = defaultWindow.interval.id

        val tabsHtml = IntervalTabsHtml.generateIntervalTabs(
            windows = result.slices.map { it.window },
            defaultId = defaultId,
            showIfSingle = true
        )

        // Zones are cut relative to the median engagement score, computed separately per
        // slice (each table ranks its own entries).
        val sliceContainers = result.slices.joinToString("\n") { slice ->
            val zones = ZoneClassifier.classify(slice.entries.map { it.engagementScore }, zoneNames, zoneMultipliers)
            val maxScore = slice.entries.map { it.engagementScore }.maxOrNull() ?: 1.0
            val hiddenStyle = if (slice === defaultSlice) "" else """ style="display:none;""""
            """
            <div id="interval-${slice.window.interval.id}" class="leaderboard-container" data-interval="${slice.window.interval.id}"$hiddenStyle>
                <table class="leaderboard-table" data-sortable="true">
                    <thead>
                        ${generateTableHeader()}
                    </thead>
                    <tbody>
                        ${slice.entries.mapIndexed { index, entry ->
                            generateLeaderboardRow(entry, index, maxScore, zones.getOrNull(index))
                        }.joinToString("\n")}
                    </tbody>
                </table>
            </div>
            """
        }

        val searchTargets = result.slices.joinToString(", ") { "#interval-${it.window.interval.id} tbody tr" }

        // Summary/recommendations markup per slice, computed ONCE - the default slice's
        // markup is reused for the static body below instead of being regenerated.
        val sliceMarkup = result.slices.associate { slice ->
            slice.window.interval.id to Pair(
                generateSummarySection(slice.entries),
                generateRecommendationsSection(slice.entries)
            )
        }

        // Per-slice payload for the shared interval-switching script, serialized as JSON
        // and escaped for an inline <script>. The html values are page markup containing
        // GitLab-controlled user names: putting them into a JS template literal would let
        // a backtick or ${ in a display name break out of the string (escapeHtml does
        // not cover those characters), so the JSON path is mandatory here.
        val intervalData = result.slices.associate { slice ->
            slice.window.interval.id to IntervalTabData(
                text = mapOf(
                    "subtitle" to "${displayFormatter.format(slice.window.start)} — ${displayFormatter.format(slice.window.end)}",
                    "mrCount" to slice.mrCount.toString(),
                    "authorCount" to slice.authorCount.toString(),
                    "reviewerCount" to slice.entries.size.toString()
                ),
                html = mapOf(
                    "summary" to sliceMarkup.getValue(slice.window.interval.id).first,
                    "recommendations" to sliceMarkup.getValue(slice.window.interval.id).second
                )
            )
        }
        val intervalDataJs = escapeJsonForInlineScript(json.encodeToString(intervalData))

        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>$title</title>
    <style>
        ${ReportStyles.RESET_CSS}
        ${ReportStyles.rootPalette(accent = "#ffd700")}
        body {
            ${ReportStyles.BODY_DARK_CSS}
            padding: 20px;
        }
        ${ReportStyles.BACK_LINK_CSS}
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
        ${ReportStyles.SUMMARY_SECTION_CSS}
        .summary-card.highlight {
            background: linear-gradient(135deg, rgba(255, 215, 0, 0.15) 0%, rgba(255, 140, 0, 0.15) 100%);
            border-color: rgba(255, 215, 0, 0.3);
        }
        .summary-value {
            font-size: 28px;
            font-weight: bold;
            color: #ffd700;
        }

        /* Interval tabs */
        ${ReportStyles.TABS_CSS}

        /* Leaderboard */
        .leaderboard-container {
            max-width: 1200px;
            margin: 0 auto;
            overflow-x: auto;
        }
        ${ReportStyles.LEADERBOARD_TABLE_CSS}
        .leaderboard-table td {
            padding: 15px 12px;
            border-bottom: 1px solid rgba(255,255,255,0.05);
            vertical-align: middle;
        }
        .leaderboard-table tr.top-3 {
            background: rgba(255, 215, 0, 0.05);
        }
        .leaderboard-table tr.top-1 {
            background: linear-gradient(90deg, rgba(255, 215, 0, 0.1) 0%, transparent 100%);
        }

        /* Position */
        ${ReportStyles.POSITION_BADGE_CSS}
        .position.gold { background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%); color: #000; }
        .position.silver { background: linear-gradient(135deg, #c0c0c0 0%, #a0a0a0 100%); color: #000; }
        .position.bronze { background: linear-gradient(135deg, #cd7f32 0%, #a0522d 100%); color: #fff; }

        .zone-badge {
            display: inline-block;
            padding: 4px 10px;
            border-radius: 12px;
            background: rgba(255,255,255,0.08);
            color: #ccc;
            font-size: 12px;
            white-space: nowrap;
        }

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
        ${ReportStyles.avatarImgCss(".user-avatar")}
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
        ${ReportStyles.TOOLTIP_BASE_CSS}
            max-width: 300px;
        }
        .tooltip .easter-egg-hint {
            color: #ffd700;
            font-style: italic;
            margin-top: 4px;
            font-size: 11px;
        }

        /* Search */
        ${ReportStyles.SEARCH_INPUT_CSS}
        .search-container {
            max-width: 1200px;
            margin: 0 auto 15px;
        }

        /* Sortable headers */
        ${ReportStyles.SORTABLE_TH_CSS}
    </style>
</head>
<body>
    <a href="index.html" class="back-link">← На главную</a>
    <div class="header">
        <h1>$title</h1>
        <p class="subtitle" data-interval-text="subtitle">${displayFormatter.format(defaultSlice.window.start)} — ${displayFormatter.format(defaultSlice.window.end)}</p>
        <p class="subtitle" style="font-size: 12px;">Данные страницы: ${displayFormatter.format(result.periodStart)} — ${displayFormatter.format(result.periodEnd)}</p>
        <div class="period-info" id="period-info">
            <div class="period-badge"><strong id="mr-count" data-interval-text="mrCount">${defaultSlice.mrCount}</strong> Merge Requests</div>
            <div class="period-badge"><strong id="author-count" data-interval-text="authorCount">${defaultSlice.authorCount}</strong> авторов</div>
            <div class="period-badge"><strong id="reviewer-count" data-interval-text="reviewerCount">${defaultSlice.entries.size}</strong> ревьюверов</div>
        </div>
    </div>

    <div class="summary-section" id="summary-section" data-interval-html="summary">
        ${sliceMarkup.getValue(defaultId).first}
    </div>

    <div class="search-container">
        <input
            type="text"
            class="search-input"
            placeholder="Поиск по имени или username..."
            data-search-target="$searchTargets"
        >
    </div>

    $tabsHtml

    $sliceContainers

    <div class="recommendations-section" id="recommendations" data-interval-html="recommendations">
        ${sliceMarkup.getValue(defaultId).second}
    </div>

    <script>
        const intervalData = $intervalDataJs;

        ${ReportScripts.INTERVAL_TABS_JS}
        ${ReportScripts.TOOLTIP_HANDLER_JS}
        ${ReportScripts.SORTABLE_TABLE_JS}
        ${ReportScripts.SEARCH_FILTER_JS}
        initSortableTables();
        initSearchFilters();
    </script>
</body>
</html>
""".trimIndent()
    }

    /**
     * Sortable header row shared by all interval-slice tables: they all use the
     * same columns, so this is generated once and reused instead of being duplicated.
     * `data-sort-key` is informational only (not read by the JS) - kept for readability
     * and to make the intent of each column explicit next to the matching `data-sort-value`
     * on its `<td>` in [generateLeaderboardRow].
     */
    private fun generateTableHeader(): String {
        return """
                <tr>
                    <th class="sortable" data-sort-key="position">#</th>
                    <th class="sortable" data-sort-key="user">Ревьювер</th>
                    <th class="sortable" data-sort-key="score" style="text-align:center;">Score</th>
                    <th class="sortable" data-sort-key="approves" style="text-align:center;">Аппрувы</th>
                    <th class="sortable" data-sort-key="threads" style="text-align:center;">Треды</th>
                    <th class="sortable" data-sort-key="comments" style="text-align:center;">Комменты</th>
                    <th class="sortable" data-sort-key="coverage" style="text-align:center;">MR Coverage</th>
                    <th class="sortable" data-sort-key="diversity" style="text-align:center;">Diversity</th>
                    <th class="sortable" data-sort-key="quality" style="text-align:center;">Качество</th>
                    <th class="sortable" data-sort-key="streak" style="text-align:center;">Streak</th>
                    <th class="sortable" data-sort-key="time" style="text-align:center;"><span data-tooltip="Медиана от открытия MR до первого комментария ревьюера (тред, одиночный коммент или ответ в чужом треде; аппрувы не считаются)">До 1-го коммента</span></th>
                    <th class="sortable" data-sort-key="self-resolve" style="text-align:center;"><span data-tooltip="Медиана от последнего чужого комментария в треде до резолва. Только треды, зарезолвленные самим автором">Резолв своих тредов</span></th>
                    <th>Достижения</th>
                    <th class="sortable" data-sort-key="zone" style="text-align:center;">Зона</th>
                </tr>
        """
    }

    /**
     * Summary cards for one interval slice: averages are computed over the slice's own
     * entries, the two duration cards are pooled medians over the raw dated values of
     * the slice's reviewers (not medians of per-reviewer medians).
     */
    private fun generateSummarySection(entries: List<ReviewLeaderboardEntry>): String {
        val topEntry = entries.firstOrNull()
        val avgEngagement = entries.takeIf { it.isNotEmpty() }?.map { it.engagementScore }?.average() ?: 0.0
        val avgCoverage = entries.takeIf { it.isNotEmpty() }?.map { it.mrCoverage }?.average() ?: 0.0
        val avgDiversity = entries.takeIf { it.isNotEmpty() }?.map { it.authorDiversity }?.average() ?: 0.0
        // Pooled medians over raw per-MR values (see ReviewerMetrics.medianDuration).
        val medianFirstComment = ReviewerMetrics.medianDuration(
            entries.flatMap { it.stats.datedFirstComments.map { d -> d.duration } }
        )?.let { formatDuration(it) } ?: "н/д"
        val medianSelfResolve = ReviewerMetrics.medianDuration(
            entries.flatMap { it.stats.datedSelfResolveDelays.map { d -> d.duration } }
        )?.let { formatDuration(it) } ?: "н/д"

        return """
        <div class="summary-grid">
            <div class="summary-card highlight">
                <div class="summary-value">${topEntry?.engagementScore?.toInt() ?: 0}</div>
                <div class="summary-label">Лидер по вовлечённости</div>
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
                <div class="summary-value">$medianFirstComment</div>
                <div class="summary-label">Медиана времени до 1-го коммента</div>
            </div>
            <div class="summary-card">
                <div class="summary-value">$medianSelfResolve</div>
                <div class="summary-label">Медиана резолва своих тредов</div>
            </div>
        </div>
    """
    }

    private fun generateLeaderboardRow(
        entry: ReviewLeaderboardEntry,
        index: Int,
        maxScore: Double,
        zone: String? = null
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

        val timeDisplay = entry.medianTimeToFirstComment?.let { formatDuration(it) } ?: "н/д"
        val timeSortValue = entry.medianTimeToFirstComment?.toMillis() ?: Long.MAX_VALUE
        val selfResolveDisplay = entry.medianSelfResolveTime?.let { formatDuration(it) } ?: "н/д"
        val selfResolveSortValue = entry.medianSelfResolveTime?.toMillis() ?: Long.MAX_VALUE
        val qualityDisplay = if (entry.reviewQuality > 0) String.format(Locale.US, "%.1f", entry.reviewQuality) else "н/д"
        // reviewQuality is 0.0 exactly when there are no approves, which the cell renders as
        // "н/д". Sorting that as 0.0 would file it among real low values like 0.2, so it gets
        // a sentinel that keeps "no data" at the bottom either way.
        val qualitySortValue = if (entry.reviewQuality > 0) entry.reviewQuality.toString() else "-1"
        val searchText = "${entry.user.name} ${entry.user.username}".lowercase()

        return """
        <tr class="$rowClass" data-search-text="${escapeHtml(searchText)}">
            <td data-sort-value="${index + 1}"><div class="position $positionClass">${index + 1}</div></td>
            <td data-sort-value="${escapeHtml(entry.user.name.lowercase())}">
                <div class="user-cell">
                    <div class="user-avatar">$avatarHtml</div>
                    <div>
                        <div class="user-name">${escapeHtml(entry.user.name)}</div>
                        <div class="user-username">@${escapeHtml(entry.user.username)}</div>
                    </div>
                </div>
            </td>
            <td data-sort-value="${entry.engagementScore}">
                <div class="score-cell" data-tooltip="Engagement Score\nАппрувы×1 + Треды×3 + Комменты×1">${String.format(Locale.US, "%.0f", entry.engagementScore)}</div>
            </td>
            <td class="metric-cell" data-sort-value="${entry.stats.approves}">
                <div class="metric-value">${entry.stats.approves}</div>
            </td>
            <td class="metric-cell" data-sort-value="${entry.stats.threads}">
                <div class="metric-value">${entry.stats.threads}</div>
            </td>
            <td class="metric-cell" data-sort-value="${entry.stats.comments}">
                <div class="metric-value">${entry.stats.comments}</div>
            </td>
            <td class="metric-cell" data-sort-value="${entry.mrCoverage}">
                <div class="metric-value" data-tooltip="MR Coverage\n${entry.stats.mrIdsWithActivity.size} из MRs">${String.format(Locale.US, "%.0f%%", entry.mrCoverage)}</div>
                <div class="metric-bar"><div class="metric-bar-fill" style="width: ${coverageBarWidth}%"></div></div>
            </td>
            <td class="metric-cell" data-sort-value="${entry.authorDiversity}">
                <div class="metric-value" data-tooltip="Author Diversity\n${entry.stats.authorIdsReviewed.size} уникальных авторов">${String.format(Locale.US, "%.0f%%", entry.authorDiversity)}</div>
                <div class="metric-bar"><div class="metric-bar-fill" style="width: ${diversityBarWidth}%"></div></div>
            </td>
            <td class="metric-cell" data-sort-value="$qualitySortValue">
                <div class="metric-value" data-tooltip="Review Quality\nТредов на аппрув">$qualityDisplay</div>
            </td>
            <td class="streak-cell" data-sort-value="${entry.streak}">
                <div class="streak-value $streakClass" data-tooltip="Текущая серия: ${entry.streak} дней\nМаксимальная: ${entry.maxStreak} дней">${entry.streak}🔥</div>
            </td>
            <td class="time-cell" data-sort-value="$timeSortValue">$timeDisplay</td>
            <td class="time-cell" data-sort-value="$selfResolveSortValue">$selfResolveDisplay</td>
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
            <td class="metric-cell" data-sort-value="${escapeHtml(zone ?: "")}">
                <div class="zone-badge">${escapeHtml(zone ?: "-")}</div>
            </td>
        </tr>
    """.trimIndent()
    }

    /** Section wrapper: heading + the recommendations themselves, swapped wholesale on tab switch. */
    private fun generateRecommendationsSection(entries: List<ReviewLeaderboardEntry>): String {
        return """
            <h3 style="font-size: 18px; margin-bottom: 15px; color: #4fc3f7;">Рекомендации</h3>
            ${generateRecommendations(entries)}
        """.trimIndent()
    }

    private fun generateRecommendations(entries: List<ReviewLeaderboardEntry>): String {
        val recommendations = mutableListOf<String>()

        // Ревьюверы с высоким охватом (хвалить)
        val highCoverageReviewers = entries.filter { it.mrCoverage >= 50.0 && it.stats.approves > 0 }
        if (highCoverageReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🌟 Высокий охват MR</div>
                    <div class="recommendation-detail">
                        ${highCoverageReviewers.take(5).map { "${escapeHtml(it.user.name)} (${String.format("%.0f%%", it.mrCoverage)})" }.joinToString(", ")} покрывают большой процент MR.
                        Отличная работа по охвату кодовой базы!
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с высокой диверсификацией (хвалить)
        val highDiversityReviewers = entries.filter { it.authorDiversity >= 70.0 && it.stats.approves > 0 }
        if (highDiversityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🤝 Командные игроки</div>
                    <div class="recommendation-detail">
                        ${highDiversityReviewers.take(5).map { "${escapeHtml(it.user.name)} (${String.format("%.0f%%", it.authorDiversity)})" }.joinToString(", ")} ревьюят MR от широкого круга авторов.
                        Это способствует лучшему обмену знаниями в команде!
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с высоким качеством (потенциальные менторы)
        val highQualityReviewers = entries.filter { it.reviewQuality >= 3.0 && it.stats.approves > 0 }
        if (highQualityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card positive">
                    <div class="recommendation-title">🛡️ Стражи качества</div>
                    <div class="recommendation-detail">
                        ${highQualityReviewers.take(5).map { "${escapeHtml(it.user.name)} (${String.format("%.1f", it.reviewQuality)} тредов/аппрув)" }.joinToString(", ")} проводят глубокие ревью.
                        Стоит рассмотреть их как менторов для остальных!
                    </div>
                </div>
            """.trimIndent())
        }

        // Медленные ревьюверы
        val slowReviewers = entries.filter {
            it.medianTimeToFirstComment != null && it.medianTimeToFirstComment.toHours() > 24 && it.stats.approves > 0
        }
        if (slowReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card">
                    <div class="recommendation-title">⏰ Время реакции</div>
                    <div class="recommendation-detail">
                        ${slowReviewers.take(3).map { "${escapeHtml(it.user.name)} (${formatDuration(it.medianTimeToFirstComment!!)})" }.joinToString(", ")} имеют большую медиану времени до 1-го коммента.
                        Возможно, стоит настроить уведомления или выделить слоты для ревью.
                    </div>
                </div>
            """.trimIndent())
        }

        // Ревьюверы с низкой диверсификацией (можно улучшить)
        val lowDiversityReviewers = entries
            .filter { it.authorDiversity < 40.0 && it.mrCoverage >= 20.0 && it.stats.approves > 0 }
            .sortedBy { it.authorDiversity }
        if (lowDiversityReviewers.isNotEmpty()) {
            recommendations.add("""
                <div class="recommendation-card">
                    <div class="recommendation-title">💡 Диверсификация авторов</div>
                    <div class="recommendation-detail">
                        ${lowDiversityReviewers.take(3).map { "${escapeHtml(it.user.name)} (${String.format("%.0f%%", it.authorDiversity)})" }.joinToString(", ")} ревьюят MR ограниченного круга авторов.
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

}
