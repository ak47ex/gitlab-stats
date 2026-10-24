package com.suenara.gitlabstats.model

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Raw statistics for a single reviewer with date-tracked data.
 */
data class ReviewerStats(
    val user: User,
    val approves: Int,
    val threads: Int,
    val comments: Int,
    val detailedComments: Int,              // Comments >= 150 characters
    val mrIdsWithActivity: Set<Long>,       // MR IDs where reviewer was active
    val authorIdsReviewed: Set<Long>,       // Unique authors reviewed
    val dailyActivity: Map<LocalDate, Int>, // Activity by date
    // One entry per MR the reviewer commented in: time from MR creation to the reviewer's
    // earliest qualifying comment (thread start, individual note or reply in someone
    // else's thread). Date = date of that earliest comment. Raw values, aggregate = median.
    val datedFirstComments: List<DatedDuration>,
    // Late-night activity counter (see LATE_NIGHT_HOUR_START), kept separate from
    // dailyActivity since that Map<LocalDate, Int> loses time-of-day and is read in
    // 20+ places (StreakCalculator, Quest.kt, CalculateDeveloperXP, ...) - same pattern
    // as GetFullUserStats.ActivityType (commit "Add table sorting, search, activity types...").
    val lateNightActivityCount: Int = 0,
    // Sum, per MR the reviewer was active in, of the span between their first and last
    // activity there - counting comments, threads and approvals alike, not just comments.
    // In hours. Backs the MARATHON_RUNNER badge.
    val totalMrEngagementHours: Double = 0.0,
    // Date-tracked data for interval-slice calculations
    val datedApproves: List<DatedActivity>,     // Approves with dates
    val datedThreads: List<DatedActivity>,      // Threads with dates
    val datedComments: List<DatedActivity>,     // Comments with dates
    val datedDetailedComments: List<DatedActivity>, // Detailed comments with dates
    val datedMrActivity: List<DatedMrActivity>, // MR activity with dates
    val datedAuthorActivity: List<DatedAuthorActivity>, // Author reviews with dates
    val datedLateNightActivity: List<DatedActivity> = emptyList(), // Late-night hits with dates, for interval-slice recalculation
    val datedMrActivitySpan: List<DatedMrActivitySpan> = emptyList(), // Per-MR first/last activity timestamp, for interval-slice recalculation
    // Self-resolve delay per thread resolved by its own author, dated by resolve date
    // (a resolve can happen much later than the thread was created). See ReviewerMetrics.selfResolveDelay.
    val datedSelfResolveDelays: List<DatedDuration> = emptyList(),
)

/**
 * Activity with date for filtering by an interval window.
 */
data class DatedActivity(
    val date: LocalDate,
    val count: Int = 1
)

/**
 * MR activity with date.
 */
data class DatedMrActivity(
    val mrId: Long,
    val date: LocalDate
)

/**
 * Author review with date.
 */
data class DatedAuthorActivity(
    val authorId: Long,
    val date: LocalDate
)

/**
 * A single reviewer activity timestamp within one MR, filed under [date] for interval-window
 * filtering. Multiple entries per MR are reduced to a first/last span when recomputing
 * MARATHON_RUNNER's metric for a window (see GetReviewLeaderboard.calculateSliceEntries).
 */
data class DatedMrActivitySpan(
    val mrId: Long,
    val date: LocalDate,
    val dateTime: LocalDateTime
)

/**
 * Duration with a date anchor for re-filtering by interval.
 */
data class DatedDuration(
    val date: LocalDate,
    val duration: Duration
)

/**
 * Single entry in the leaderboard with calculated metrics.
 */
data class ReviewLeaderboardEntry(
    val position: Int,
    val user: User,
    val engagementScore: Double,            // approves*1 + threads*3 + comments*1
    val mrCoverage: Double,                 // % of MRs with activity
    val authorDiversity: Double,            // % of unique authors reviewed
    val reviewQuality: Double,              // threads per approve
    val medianTimeToFirstComment: Duration?,  // Median time to first comment per MR
    val medianSelfResolveTime: Duration?,     // Median self-resolve delay of own threads
    val streak: Int,                        // Current streak (weekends don't break)
    val maxStreak: Int,                     // Maximum streak in period
    val badges: List<BadgeWithLevel>,
    val stats: ReviewerStats,
)

/**
 * Complete leaderboard result with team statistics.
 *
 * The master window ([periodStart]..[periodEnd]) is the range the data was collected
 * over (explicit from_date/to_date for retro reports, otherwise all time); [slices]
 * are the in-page interval views computed by filtering the dated lists to each window.
 */
data class ReviewLeaderboardResult(
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val entries: List<ReviewLeaderboardEntry>,
    val slices: List<LeaderboardSlice>,     // In-page interval views (week/month/...)
    val totalMrCount: Int,
    val totalAuthorCount: Int,
    val teamStats: TeamStats,
)

/**
 * One interval view of the leaderboard: entries recalculated for the window
 * (dated lists filtered, badges and positions rebuilt), already positioned.
 */
data class LeaderboardSlice(
    val window: IntervalWindow,
    val entries: List<ReviewLeaderboardEntry>,
    val mrCount: Int,
    val authorCount: Int
)

/**
 * Aggregated team statistics.
 */
data class TeamStats(
    val avgEngagementScore: Double,
    val avgMrCoverage: Double,
    val avgAuthorDiversity: Double,
    val mostActiveDay: LocalDate?,
    val mostQuietDay: LocalDate?,
)

/**
 * Badge types for reviewer achievements with MMORPG-style levels.
 * Includes fun references and easter eggs!
 */
enum class Badge(
    val id: String,
    val displayName: String,
    val icon: String,
    val description: String,
    val easterEgg: String? = null,
    val levels: List<BadgeLevel>
) {
    // === QUALITY BADGES ===
    QUALITY_GUARDIAN(
        id = "quality_guardian",
        displayName = "Страж качества",
        icon = "🛡️",
        description = "Тредов на аппрув",
        levels = listOf(
            BadgeLevel(1, "Щитоносец", 1.0, "🛡️"),
            BadgeLevel(2, "Защитник", 2.0, "🛡️🛡️"),
            BadgeLevel(3, "Страж", 3.0, "🛡️🛡️🛡️"),
            BadgeLevel(4, "Паладин", 4.0, "🏅"),
            BadgeLevel(5, "Ангел-хранитель", 5.0, "👼")
        )
    ),

    // === COVERAGE BADGES ===
    MR_HUNTER(
        id = "mr_hunter",
        displayName = "Охотник за MR",
        icon = "🔍",
        description = "MR Coverage %",
        easterEgg = "\"I see dead code\" - Шестое чувство",
        levels = listOf(
            BadgeLevel(1, "Следопыт", 30.0, "🔍"),
            BadgeLevel(2, "Разведчик", 50.0, "🔍🔍"),
            BadgeLevel(3, "Охотник", 70.0, "🎯"),
            BadgeLevel(4, "Снайпер", 85.0, "🎯🎯"),
            BadgeLevel(5, "Всевидящий", 95.0, "👁️")
        )
    ),

    // === DIVERSITY BADGES ===
    TEAM_PLAYER(
        id = "team_player",
        displayName = "Командный игрок",
        icon = "🤝",
        description = "Author Diversity %",
        levels = listOf(
            BadgeLevel(1, "Знакомый", 40.0, "🤝"),
            BadgeLevel(2, "Коллега", 60.0, "🤝🤝"),
            BadgeLevel(3, "Командный игрок", 80.0, "👥"),
            BadgeLevel(4, "Душа команды", 90.0, "💝"),
            BadgeLevel(5, "Мост между мирами", 95.0, "🌈")
        )
    ),

    // === STREAK BADGES ===
    STREAK_MASTER(
        id = "streak_master",
        displayName = "Streak мастер",
        icon = "🔥",
        description = "Дней подряд",
        easterEgg = "\"I'm on fire!\" - Higher Ground",
        levels = listOf(
            BadgeLevel(1, "Искра", 3.0, "✨"),
            BadgeLevel(2, "Пламя", 5.0, "🔥"),
            BadgeLevel(3, "Пожар", 10.0, "🔥🔥"),
            BadgeLevel(4, "Инферно", 20.0, "💥"),
            BadgeLevel(5, "Феникс", 30.0, "🦅")
        )
    ),

    // === SPEED BADGES ===
    SPEEDY_REVIEWER(
        id = "speedy_reviewer",
        displayName = "Скоростной ревьювер",
        icon = "⚡",
        description = "Медиана времени до 1-го комментария (часы, меньше = лучше)",
        easterEgg = "\"Gotta go fast!\" - Sonic",
        levels = listOf(
            BadgeLevel(1, "Быстрый", 8.0, "⚡"),
            BadgeLevel(2, "Проворный", 4.0, "⚡⚡"),
            BadgeLevel(3, "Молниеносный", 2.0, "⚡⚡⚡"),
            BadgeLevel(4, "Флэш", 1.0, "💨"),
            BadgeLevel(5, "Мгновенный", 0.5, "🚀")
        )
    ),

    // === MENTOR BADGES ===
    MENTOR(
        id = "mentor",
        displayName = "Наставник",
        icon = "📚",
        description = "% развёрнутых комментариев (≥150 символов)",
        easterEgg = "\"Do or do not. There is no try.\" - Yoda",
        levels = listOf(
            BadgeLevel(1, "Студент", 20.0, "📖"),
            BadgeLevel(2, "Учитель", 30.0, "📚"),
            BadgeLevel(3, "Профессор", 40.0, "🎓"),
            BadgeLevel(4, "Мудрец", 50.0, "🧙"),
            BadgeLevel(5, "Йода", 60.0, "👾")
        )
    ),

    // === APPROVAL BADGES ===
    APPROVAL_MACHINE(
        id = "approval_machine",
        displayName = "Машина аппрувов",
        icon = "✅",
        description = "Количество аппрувов",
        easterEgg = "\"Approved with a vengeance\" - Криминальное чтиво",
        levels = listOf(
            BadgeLevel(1, "Новичок", 50.0, "✅"),
            BadgeLevel(2, "Аппрувер", 100.0, "✅✅"),
            BadgeLevel(3, "Профи", 200.0, "💯"),
            BadgeLevel(4, "Машина", 500.0, "🤖"),
            BadgeLevel(5, "Легенда", 1000.0, "👑")
        )
    ),

    // === THREAD BADGES ===
    THREAD_STARTER(
        id = "thread_starter",
        displayName = "Инициатор дискуссий",
        icon = "💬",
        description = "Количество тредов",
        levels = listOf(
            BadgeLevel(1, "Спрашивающий", 50.0, "❓"),
            BadgeLevel(2, "Собеседник", 100.0, "💬"),
            BadgeLevel(3, "Дискутант", 200.0, "💬💬"),
            BadgeLevel(4, "Оратор", 500.0, "📢"),
            BadgeLevel(5, "Влиятельный", 1000.0, "📣")
        )
    ),

    // === COMMENTATOR BADGES ===
    COMMENTATOR(
        id = "commentator",
        displayName = "Комментатор",
        icon = "📝",
        description = "Количество комментариев",
        easterEgg = "\"Comments are the poetry of code\" - Неизвестный мудрец",
        levels = listOf(
            BadgeLevel(1, "Заметщик", 100.0, "📝"),
            BadgeLevel(2, "Писатель", 250.0, "📝📝"),
            BadgeLevel(3, "Автор", 500.0, "✍️"),
            BadgeLevel(4, "Блогер", 1000.0, "📜"),
            BadgeLevel(5, "Хроникёр", 2000.0, "📚")
        )
    ),

    // === ENGAGEMENT BADGES ===
    ENGAGEMENT_CHAMPION(
        id = "engagement_champion",
        displayName = "Чемпион вовлечённости",
        icon = "⭐",
        description = "Engagement Score",
        levels = listOf(
            BadgeLevel(1, "Участник", 500.0, "⭐"),
            BadgeLevel(2, "Активист", 1000.0, "⭐⭐"),
            BadgeLevel(3, "Чемпион", 2500.0, "🌟"),
            BadgeLevel(4, "Суперзвезда", 5000.0, "💫"),
            BadgeLevel(5, "Легенда", 10000.0, "✨")
        )
    ),

    // === EASTER EGG BADGES ===

    NIGHT_OWL(
        id = "night_owl",
        displayName = "Ночная сова",
        icon = "🦉",
        description = "Активностей с 22:00 до 6:00 (по времени сервера GitLab)",
        easterEgg = "\"Burn the midnight oil\" - Поговорка",
        levels = listOf(
            BadgeLevel(1, "Сова", 10.0, "🦉"),
            BadgeLevel(2, "Ночной дожор", 25.0, "🌙"),
            BadgeLevel(3, "Полуночник", 50.0, "🦉🦉"),
            BadgeLevel(4, "Вампир", 100.0, "🧛"),
            BadgeLevel(5, "Бессонница", 200.0, "😵")
        )
    ),

    PERFECTIONIST(
        id = "perfectionist",
        displayName = "Перфекционист",
        icon = "💎",
        description = "Соотношение тредов к комментариям (много тредов)",
        easterEgg = "\"Perfect is the enemy of good\" - Вольтер",
        // Thresholds fitted to the observed distribution (609 records, four teams, 05.08.2026):
        // median 0.33, p90 0.63, max 0.87 - so 58% of people reach L1 and 4% reach L5. The metric
        // cannot exceed 1.0 by construction (every thread contributes at least one comment), which
        // is why the original 1.5-5.0 range awarded this badge to nobody.
        levels = listOf(
            BadgeLevel(1, "Старательный", 0.3, "💎"),
            BadgeLevel(2, "Дотошный", 0.4, "💎💎"),
            BadgeLevel(3, "Перфекционист", 0.5, "💎💎💎"),
            BadgeLevel(4, "Хирург", 0.6, "🔬"),
            BadgeLevel(5, "Ювелир", 0.7, "💍")
        )
    ),

    GHOST_REVIEWER(
        id = "ghost_reviewer",
        displayName = "Призрак ревью",
        icon = "👻",
        description = "Много аппрувов, мало комментариев",
        easterEgg = "\"I see without being seen\" - Ghost protocol",
        levels = listOf(
            BadgeLevel(1, "Тень", 0.1, "👤"),
            BadgeLevel(2, "Невидимка", 0.2, "👻"),
            BadgeLevel(3, "Призрак", 0.5, "👻👻"),
            BadgeLevel(4, "Фантом", 1.0, "🫥"),
            BadgeLevel(5, "Каспер", 2.0, "👻👻👻")
        )
    ),

    MARATHON_RUNNER(
        id = "marathon_runner",
        displayName = "Марафонец",
        icon = "🏃",
        description = "Суммарное время между первым и последним комментом в MR (часы)",
        levels = listOf(
            BadgeLevel(1, "Спринтер", 24.0, "🏃"),
            BadgeLevel(2, "Бегун", 72.0, "🏃💨"),
            BadgeLevel(3, "Марафонец", 168.0, "🏃🏃"),
            BadgeLevel(4, "Ультрамарафонец", 336.0, "🏃‍♂️🔥"),
            BadgeLevel(5, "Железный человек", 720.0, "🦾")
        )
    ),

    MR_HOARDER(
        id = "mr_hoarder",
        displayName = "Коллекционер MR",
        icon = "📦",
        description = "Уникальных MR с активностью",
        levels = listOf(
            BadgeLevel(1, "Собиратель", 50.0, "📦"),
            BadgeLevel(2, "Коллекционер", 100.0, "📦📦"),
            BadgeLevel(3, "Дракон", 250.0, "🐉"),
            BadgeLevel(4, "Сокровищница", 500.0, "🏛️"),
            BadgeLevel(5, "Хранитель", 1000.0, "🗿")
        )
    ),

    // Fun badges
    CURIOUS_CAT(
        id = "curious_cat",
        displayName = "Любопытный кот",
        icon = "🐱",
        description = "Ревью MR от множества разных авторов (diversity × coverage)",
        easterEgg = "\"Curiosity killed the cat, but satisfaction brought it back\"",
        // Thresholds fitted to the observed distribution (613 records, four teams, 05.08.2026):
        // median 0.12, p90 1.26, max 5.58 - so 34% of people reach L1 and 2% reach L5. The metric
        // multiplies two percentages and divides by 100, so the original 500-5000 range was two
        // orders of magnitude above anything achievable and awarded this badge to nobody.
        levels = listOf(
            BadgeLevel(1, "Котёнок", 0.3, "🐱"),
            BadgeLevel(2, "Исследователь", 0.6, "🐱🐱"),
            BadgeLevel(3, "Любопытный", 1.0, "😺"),
            BadgeLevel(4, "Детектив", 2.0, "🕵️"),
            BadgeLevel(5, "Шерлок", 3.0, "🔍🐱")
        )
    ),

    SWISS_KNIFE(
        id = "swiss_knife",
        displayName = "Швейцарский нож",
        icon = "🔪",
        description = "Баланс между аппрувами, тредами и комментариями",
        levels = listOf(
            BadgeLevel(1, "Инструмент", 0.3, "🔧"),
            BadgeLevel(2, "Мультитул", 0.4, "🛠️"),
            BadgeLevel(3, "Швейцарский нож", 0.5, "🔪"),
            BadgeLevel(4, "Мастер на все руки", 0.6, "🧰"),
            BadgeLevel(5, "Трансформер", 0.7, "🤖")
        )
    );

    companion object {
        /**
         * Get badge level for a given metric value.
         * For most badges, higher = better.
         */
        fun findLevel(badge: Badge, value: Double): BadgeLevel? {
            return badge.levels.sortedByDescending { it.threshold }.firstOrNull { value >= it.threshold }
        }

        /**
         * Get badge level for inverse metrics (lower = better, like time).
         */
        fun findLevelInverse(badge: Badge, value: Double): BadgeLevel? {
            return badge.levels.sortedBy { it.threshold }.firstOrNull { value <= it.threshold }
        }
    }
}

/**
 * Badge level definition.
 */
data class BadgeLevel(
    val level: Int,
    val title: String,
    val threshold: Double,
    val icon: String
)

/**
 * Badge with achieved level.
 */
data class BadgeWithLevel(
    val badge: Badge,
    val level: BadgeLevel,
    val value: Double
) {
    val displayIcon: String get() = level.icon
    val displayText: String get() = "${badge.displayName} ${level.title}"
}
