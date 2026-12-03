package com.suenara.gitlabstats.usecase

import com.suenara.gitlabstats.L
import com.suenara.gitlabstats.model.DeveloperXP
import com.suenara.gitlabstats.model.IntervalWindow
import com.suenara.gitlabstats.model.QuestPeriod
import com.suenara.gitlabstats.model.ReportIntervals
import com.suenara.gitlabstats.model.TeamAchievementStatus
import com.suenara.gitlabstats.model.TeamAchievementsResult
import com.suenara.gitlabstats.model.UserQuest
import com.suenara.gitlabstats.model.UserQuestStatus
import com.suenara.gitlabstats.usecase.html.AvatarHtml.generateAvatarHtml
import com.suenara.gitlabstats.usecase.html.HtmlEscaping.escapeHtml
import com.suenara.gitlabstats.usecase.html.IntervalTabData
import com.suenara.gitlabstats.usecase.html.IntervalTabsHtml
import com.suenara.gitlabstats.usecase.html.ReportScripts
import com.suenara.gitlabstats.usecase.html.ReportStyles
import com.suenara.gitlabstats.util.StreakCalculator
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One interval view of the gamification report: stats, quest statuses and team
 * achievements computed for that window (quests anchor their windows to
 * [window].end - the existing questPeriodEnd mechanism).
 */
data class GamificationSlice(
    val window: IntervalWindow,
    val stats: Collection<GetFullUserStats.UserFullStats>,
    val quests: List<UserQuestStatus>,
    val achievements: TeamAchievementsResult
)

/**
 * Generates a comprehensive gamification report with XP, levels, quests, and team achievements.
 *
 * Also optionally generates a standalone profile page per player (see [invoke] `generateProfiles`
 * and [generateProfilePage]).
 */
class GenerateGamificationReport {

    suspend operator fun invoke(
        fileName: String,
        slices: List<GamificationSlice>,
        title: String = "Gamification Report",
        generateProfiles: Boolean = false
    ) {
        val xpCalculator = CalculateDeveloperXP()

        // XP per user per slice, computed ONCE and shared by the page and the profile
        // pages (previously the default slice's XP map was computed twice).
        val xpsBySlice = slices.associateWith { slice ->
            slice.stats.associateWith { stats -> xpCalculator(stats) }
        }

        // Default interval: "month" (retro reports carry a single CUSTOM window).
        val defaultSlice = ReportIntervals.defaultSlice(slices) { it.window }

        val html = generateHtml(fileName, title, slices, xpsBySlice, defaultSlice, generateProfiles)
        val file = File("reports/$fileName.html")
        file.parentFile.mkdirs()
        file.writeText(html)

        if (generateProfiles) {
            // Player profile pages are generated for the DEFAULT interval only - one
            // page per player per report, not one per interval tab; the profiles exist
            // to be linked from the report's default view (cards in other tabs render
            // without the profile link, see generateHtml).
            val userXps = xpsBySlice.getValue(defaultSlice)
            for (userStats in defaultSlice.stats) {
                val xp = userXps[userStats] ?: continue
                val questStatus = defaultSlice.quests.find { it.user.id == userStats.user.id }
                val profileHtml = generateProfilePage(
                    fileName, title, userStats, xp, questStatus,
                    defaultSlice.window.start to defaultSlice.window.end
                )
                val profileFile = File("reports/${profileFileName(fileName, userStats.user.username)}.html")
                profileFile.parentFile.mkdirs()
                profileFile.writeText(profileHtml)
            }
        }
    }

    /**
     * Builds the profile page file name for a given player, without extension.
     *
     * Prefixed with the parent report's [fileName] so profiles from different reports (e.g. two
     * projects, or "full period" vs "last month" runs of the same project) never collide - two
     * gamification reports for the same project overwrite the same profile otherwise.
     *
     * GitLab usernames may contain dots and dashes (both allowed here), but are not guaranteed to
     * be a safe plain file name in general - sanitizing keeps the result matching
     * `InjectReportNavigation.SAFE_OUTPUT_NAME` (td-014) so a profile could be linked from the
     * cross-report navigation menu if it were ever registered there.
     */
    private fun profileFileName(reportFileName: String, username: String): String {
        val sanitizedUsername = username.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "$reportFileName-profile-$sanitizedUsername"
    }

    private fun generateHtml(
        fileName: String,
        title: String,
        slices: List<GamificationSlice>,
        xpsBySlice: Map<GamificationSlice, Map<GetFullUserStats.UserFullStats, DeveloperXP>>,
        defaultSlice: GamificationSlice,
        generateProfiles: Boolean
    ): String {
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

        val tabsHtml = IntervalTabsHtml.generateIntervalTabs(
            windows = slices.map { it.window },
            defaultId = defaultSlice.window.interval.id
        )

        fun subtitleFor(slice: GamificationSlice): String =
            "${displayFormatter.format(slice.window.start)} — ${displayFormatter.format(slice.window.end)} • ${slice.stats.size} игроков"

        // Each interval renders its own team section and player leaderboard; XP comes
        // from the per-slice maps computed once in [invoke].
        val sliceSections = slices.joinToString("\n") { slice ->
            val userXps = xpsBySlice.getValue(slice)
            // Username breaks ties so players with equal XP keep a stable order.
            val sortedStats = slice.stats.sortedWith(
                compareByDescending<GetFullUserStats.UserFullStats> { userXps[it]?.xp ?: 0L }
                    .thenBy { it.user.username }
            )
            val hiddenStyle = if (slice === defaultSlice) "" else """ style="display:none;""""
            """
            <div data-interval="${slice.window.interval.id}"$hiddenStyle>
                ${generateTeamSection(slice.achievements)}

                <div class="leaderboard-section">
                    <div class="section-title">🏆 Лидерборд</div>
                    <div class="leaderboard-grid">
                        ${sortedStats.mapIndexed { index, userStats ->
                            // Progress for the CI log: card generation fetches an avatar per
                            // player, so a stalled run and a slow run look identical without
                            // a counter. Every tenth card prints how far the leaderboard got.
                            if ((index + 1) % 10 == 0) {
                                L.info("Gamification: player cards ${index + 1}/${sortedStats.size}")
                            }
                            // Profile pages exist only for the default interval; a link
                            // from another tab would point to a file that is never written.
                            val profileHref = if (generateProfiles && slice === defaultSlice) {
                                "${profileFileName(fileName, userStats.user.username)}.html"
                            } else null
                            generatePlayerCard(
                                index + 1, userStats, userXps[userStats]!!,
                                slice.quests.find { it.user.id == userStats.user.id },
                                profileHref
                            )
                        }.joinToString("\n")}
                    </div>
                </div>
            </div>
            """
        }

        // Serialized via the shared builder (IntervalTabsHtml.intervalDataJs) - see its
        // doc comment for why a hand-built JS object literal is not allowed.
        val intervalDataJs = IntervalTabsHtml.intervalDataJs(
            slices.associate { slice ->
                slice.window.interval.id to IntervalTabData(
                    text = mapOf("subtitle" to subtitleFor(slice))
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
        ${ReportStyles.avatarImgCss(".player-avatar")}
        .player-info { flex: 1; }
        .player-name { color: #fff; font-weight: bold; font-size: 16px; }
        .player-name-link { color: inherit; text-decoration: none; }
        .player-name-link:hover { text-decoration: underline; color: #4fc3f7; }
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
    <a href="index.html" class="back-link">← На главную</a>
    <h1>$title</h1>
    <p class="subtitle" data-interval-text="subtitle">${subtitleFor(defaultSlice)}</p>

    $tabsHtml

    $sliceSections

    <script>
        const intervalData = $intervalDataJs;

        ${ReportScripts.INTERVAL_TABS_JS}
        ${ReportScripts.AVATAR_FALLBACK_JS}
    </script>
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
        questStatus: UserQuestStatus?,
        profileHref: String?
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
                    <div class="player-name">${
                        if (profileHref != null) """<a href="${escapeHtml(profileHref)}" class="player-name-link">${escapeHtml(stats.user.name)}</a>"""
                        else escapeHtml(stats.user.name)
                    }</div>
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

    /**
     * Standalone page for a single player: level/class progress, quests, a values-only
     * contribution breakdown (no formulas/weights, see [ReportStyles] comment convention and
     * `scoreBreakdownTooltip` in GenerateUserStatsHtml.kt for the established pattern), and an
     * in-period activity trend built from [GetFullUserStats.UserFullStats.dailyActivityByType].
     *
     * Not registered in [com.suenara.gitlabstats.storage.ReportRegistry] - see the doc comment
     * on [invoke]'s `generateProfiles` parameter for why.
     */
    private fun generateProfilePage(
        reportFileName: String,
        reportTitle: String,
        stats: GetFullUserStats.UserFullStats,
        xp: DeveloperXP,
        questStatus: UserQuestStatus?,
        dateRange: Pair<LocalDate, LocalDate>
    ): String {
        val (startDate, endDate) = dateRange
        val displayFormatter = DateTimeFormatter.ofPattern("dd MMM")
        val initials = stats.user.name.split(" ").map { it.first() }.take(2).joinToString("")
        val maxStreak = StreakCalculator.calculateMaxStreak(stats.dailyActivity)
        val currentStreak = StreakCalculator.calculateCurrentStreak(stats.dailyActivity, endDate)

        val quests = questStatus?.quests.orEmpty()
        // Group by period, then sort within a group by remaining progress (closest to
        // completion first) - so a page with 10+ quests doesn't need scanning to find what
        // is almost done. Quest id breaks ties for a reproducible order.
        val questsByPeriod = quests
            .groupBy { it.quest.period }
            .toSortedMap(compareBy { it.ordinal })

        return """
<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>${escapeHtml(stats.user.name)} - $reportTitle</title>
    <style>
        ${ReportStyles.RESET_CSS}
        ${ReportStyles.rootPalette()}
        body {
            ${ReportStyles.BODY_SOFT_CSS}
            padding: 20px;
        }
        ${ReportStyles.BACK_LINK_CSS}
        .profile-container { max-width: 900px; margin: 0 auto; }
        .profile-header {
            display: flex;
            align-items: center;
            gap: 20px;
            background: rgba(255, 255, 255, 0.05);
            border-radius: 16px;
            padding: 25px;
            margin-bottom: 20px;
            border: 1px solid rgba(255, 255, 255, 0.1);
        }
        .profile-avatar {
            width: 80px;
            height: 80px;
            border-radius: 50%;
            background: linear-gradient(135deg, #4fc3f7 0%, #7c4dff 100%);
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 28px;
            font-weight: bold;
            color: white;
            flex-shrink: 0;
            background-size: cover;
            background-position: center;
        }
        ${ReportStyles.avatarImgCss(".profile-avatar")}
        .profile-name { font-size: 26px; font-weight: bold; color: #fff; }
        .profile-username { color: #888; font-size: 14px; margin-top: 4px; }
        .profile-class {
            display: inline-flex;
            align-items: center;
            gap: 6px;
            padding: 5px 12px;
            border-radius: 12px;
            font-size: 13px;
            margin-top: 8px;
        }
        .profile-class-desc { color: #888; font-size: 12px; margin-top: 6px; }

        .section {
            background: rgba(255, 255, 255, 0.05);
            border-radius: 16px;
            padding: 25px;
            margin-bottom: 20px;
            border: 1px solid rgba(255, 255, 255, 0.1);
        }
        .section-title {
            font-size: 18px;
            color: #fff;
            margin-bottom: 18px;
            display: flex;
            align-items: center;
            gap: 8px;
        }

        .level-header {
            display: flex;
            justify-content: space-between;
            align-items: baseline;
            margin-bottom: 10px;
        }
        .level-number { font-size: 32px; font-weight: bold; color: #4fc3f7; }
        .level-xp { color: #888; font-size: 13px; }
        .level-progress {
            height: 10px;
            background: rgba(255, 255, 255, 0.1);
            border-radius: 5px;
            overflow: hidden;
        }
        .level-progress-bar {
            height: 100%;
            background: linear-gradient(90deg, #4fc3f7, #7c4dff);
            border-radius: 5px;
        }
        .level-next { text-align: right; font-size: 12px; color: #666; margin-top: 6px; }

        .breakdown-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
            gap: 12px;
        }
        .breakdown-item {
            background: rgba(255, 255, 255, 0.03);
            border-radius: 10px;
            padding: 14px;
            text-align: center;
        }
        .breakdown-value { font-size: 20px; font-weight: bold; color: #4fc3f7; }
        .breakdown-label { font-size: 11px; color: #888; margin-top: 4px; }

        .quest-period-title {
            font-size: 13px;
            color: #888;
            text-transform: uppercase;
            letter-spacing: 0.5px;
            margin: 16px 0 8px;
        }
        .quest-period-title:first-child { margin-top: 0; }
        .quest-list { display: flex; flex-direction: column; gap: 8px; }
        .quest-row {
            display: flex;
            align-items: center;
            gap: 12px;
            padding: 10px 14px;
            border-radius: 10px;
            background: rgba(255, 255, 255, 0.03);
            border: 1px solid rgba(255, 255, 255, 0.05);
        }
        .quest-row.completed { background: rgba(76, 175, 80, 0.1); border-color: rgba(76, 175, 80, 0.25); }
        .quest-icon { font-size: 20px; flex-shrink: 0; }
        .quest-info { flex: 1; min-width: 0; }
        .quest-name { color: #fff; font-size: 14px; font-weight: bold; }
        .quest-desc { color: #888; font-size: 12px; margin-top: 2px; }
        .quest-progress-track {
            height: 6px;
            background: rgba(255, 255, 255, 0.1);
            border-radius: 3px;
            overflow: hidden;
            margin-top: 6px;
        }
        .quest-progress-bar { height: 100%; border-radius: 3px; background: #4fc3f7; }
        .quest-row.completed .quest-progress-bar { background: #4CAF50; }
        .quest-progress-text { flex-shrink: 0; font-size: 12px; color: #888; min-width: 70px; text-align: right; }

        .trend-wrapper { overflow-x: auto; }
        .trend-chart { display: block; }
        .trend-note { font-size: 12px; color: #666; margin-top: 10px; }

        ${ReportStyles.TOOLTIP_BASE_CSS}
            max-width: 260px;
        }
    </style>
</head>
<body>
    <div class="profile-container">
        <a href="$reportFileName.html" class="back-link">← К лидерборду ($reportTitle)</a>

        <div class="profile-header">
            <div class="profile-avatar">${generateAvatarHtml(stats.user.avatarUrl, initials)}</div>
            <div>
                <div class="profile-name">${escapeHtml(stats.user.name)}</div>
                <div class="profile-username">@${escapeHtml(stats.user.username)}</div>
                <div class="profile-class" style="background: ${xp.developerClass.color}33; color: ${xp.developerClass.color}">
                    ${xp.developerClass.icon} ${xp.developerClass.displayName}
                </div>
                <div class="profile-class-desc">${escapeHtml(xp.developerClass.description)}</div>
            </div>
        </div>

        <div class="section">
            <div class="section-title">⭐ Уровень</div>
            <div class="level-header">
                <div>
                    <span class="level-number">${xp.level}</span>
                    <span style="color: #666; font-size: 14px;"> уровень</span>
                </div>
                <div class="level-xp">${String.format("%,d", xp.xp)} XP</div>
            </div>
            <div class="level-progress">
                <div class="level-progress-bar" style="width: ${String.format(Locale.US, "%.1f", xp.progressPercent)}%"></div>
            </div>
            <div class="level-next">${String.format("%,d", xp.xpToNextLevel)} XP до следующего уровня</div>
        </div>

        <div class="section">
            <div class="section-title">📈 Из чего складывается вклад</div>
            <div class="breakdown-grid">
                ${generateBreakdownItem(stats.mrMerged.toString(), "MR вмёржено")}
                ${generateBreakdownItem(stats.mrOpened.toString(), "MR открыто")}
                ${generateBreakdownItem(stats.locTotal.toString(), "Строк кода (LOC)")}
                ${generateBreakdownItem(stats.threads.toString(), "Тредов поставлено")}
                ${generateBreakdownItem(stats.threadsReceivedOnMr.toString(), "Тредов получено")}
                ${generateBreakdownItem(stats.approves.toString(), "Аппрувы")}
                ${generateBreakdownItem(stats.comments.toString(), "Комментарии")}
                ${generateBreakdownItem("$currentStreak / $maxStreak", "Streak (текущий / макс.)")}
                ${generateBreakdownItem(String.format(Locale.US, "%.1f", stats.qualityScore), "Quality score")}
            </div>
        </div>

        <div class="section">
            <div class="section-title">🎯 Квесты (${quests.count { it.completed }}/${quests.size} выполнено)</div>
            ${questsByPeriod.entries.joinToString("\n") { (period, periodQuests) ->
                """
                <div class="quest-period-title">${questPeriodLabel(period)}</div>
                <div class="quest-list">
                    ${periodQuests
                        .sortedWith(compareByDescending<UserQuest> { it.progress }.thenBy { it.quest.id })
                        .joinToString("\n") { generateQuestRow(it) }}
                </div>
                """
            }}
        </div>

        ${generateActivityTrendSection(stats, startDate, endDate)}
    </div>

    <script>
        ${ReportScripts.AVATAR_FALLBACK_JS}
        ${ReportScripts.TOOLTIP_HANDLER_JS}
    </script>
</body>
</html>
        """.trimIndent()
    }

    private fun generateBreakdownItem(value: String, label: String): String = """
        <div class="breakdown-item">
            <div class="breakdown-value">$value</div>
            <div class="breakdown-label">${escapeHtml(label)}</div>
        </div>
    """

    private fun questPeriodLabel(period: QuestPeriod): String = when (period) {
        QuestPeriod.DAILY -> "Ежедневные"
        QuestPeriod.WEEKLY -> "Еженедельные"
        QuestPeriod.MONTHLY -> "Ежемесячные"
        QuestPeriod.ONE_TIME -> "Разовые"
    }

    private fun generateQuestRow(userQuest: UserQuest): String {
        val progressPercent = (userQuest.progress * 100).toInt().coerceIn(0, 100)
        return """
        <div class="quest-row ${if (userQuest.completed) "completed" else ""}">
            <div class="quest-icon">${userQuest.quest.icon}</div>
            <div class="quest-info">
                <div class="quest-name">${escapeHtml(userQuest.quest.name)}</div>
                <div class="quest-desc">${escapeHtml(userQuest.quest.description)}</div>
                <div class="quest-progress-track">
                    <div class="quest-progress-bar" style="width: $progressPercent%"></div>
                </div>
            </div>
            <div class="quest-progress-text">${if (userQuest.completed) "Выполнено" else escapeHtml(userQuest.progressText)}</div>
        </div>
        """
    }

    /**
     * In-period activity trend: weekly totals of the same activity kinds already tracked in
     * [GetFullUserStats.UserFullStats.dailyActivityByType], rendered as a plain SVG bar chart
     * (no external charting library - see CLAUDE.md).
     *
     * This is *not* the cross-period dynamics (that would need comparable data from other
     * report runs, which this generator does not read - reports/ and summary/ are write-only).
     * It only shows how the developer's own activity moved week to week *inside* the current
     * report's date range, which is data this generator already has.
     */
    private fun generateActivityTrendSection(
        stats: GetFullUserStats.UserFullStats,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        if (stats.dailyActivityByType.isEmpty()) return ""

        // Align to Monday-started weeks, same alignment GenerateUserStatsHtml.generateCalendar
        // uses for its heatmap, so week boundaries read the same way across reports.
        var weekStart = startDate
        while (weekStart.dayOfWeek.value != 1) {
            weekStart = weekStart.minusDays(1)
        }

        data class Week(val start: LocalDate, val end: LocalDate, val total: Int)

        val weeks = mutableListOf<Week>()
        var current = weekStart
        while (!current.isAfter(endDate)) {
            val weekEnd = current.plusDays(6)
            var total = 0
            var day = current
            while (!day.isAfter(weekEnd) && !day.isAfter(endDate)) {
                // Real events only: the remaining ActivityType values label those same events a
                // second time for quest windows, so summing everything inflates the bars.
                // See ActivityType.countsTowardDailyTotal.
                total += stats.dailyActivityByType[day]
                    ?.filterKeys { it.countsTowardDailyTotal }
                    ?.values?.sum() ?: 0
                day = day.plusDays(1)
            }
            weeks.add(Week(current, minOf(weekEnd, endDate), total))
            current = current.plusWeeks(1)
        }

        if (weeks.all { it.total == 0 }) return ""

        val maxTotal = weeks.maxOf { it.total }.coerceAtLeast(1)
        val weekFormatter = DateTimeFormatter.ofPattern("dd.MM")
        val barWidth = 28
        val gap = 10
        val chartHeight = 100
        val width = weeks.size * (barWidth + gap) + gap

        val bars = weeks.mapIndexed { index, week ->
            val barHeight = (week.total.toFloat() / maxTotal * (chartHeight - 20)).coerceAtLeast(if (week.total > 0) 3f else 0f)
            val x = gap + index * (barWidth + gap)
            val y = chartHeight - barHeight
            val tooltip = "${weekFormatter.format(week.start)} - ${weekFormatter.format(week.end)}: ${week.total} активностей"
            """
            <g data-tooltip="$tooltip">
                <rect x="$x" y="${y.toInt()}" width="$barWidth" height="${barHeight.toInt().coerceAtLeast(1)}" rx="3" fill="#4fc3f7"/>
                <text x="${x + barWidth / 2}" y="${chartHeight + 14}" text-anchor="middle" font-size="9" fill="#888">${weekFormatter.format(week.start)}</text>
            </g>
            """
        }.joinToString("\n")

        return """
        <div class="section">
            <div class="section-title">📊 Динамика активности за период (по неделям)</div>
            <div class="trend-wrapper">
                <svg class="trend-chart" viewBox="0 0 $width ${chartHeight + 24}" width="$width" height="${chartHeight + 24}">
                    $bars
                </svg>
            </div>
            <div class="trend-note">Учитываются созданные треды, открытые и вмёрженные MR за каждую неделю отчётного периода.</div>
        </div>
        """
    }
}
