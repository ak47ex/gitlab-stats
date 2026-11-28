# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working in this repository.

# GitLab Stats

CLI-утилита на Kotlin для сбора статистики из GitLab API. Позволяет получать информацию о ревьюверах, merge requests и генерировать отчеты в CSV и HTML форматах.

## Сборка и запуск

```bash
# Сборка fat JAR (создает build/libs/gitlab-stats-1.0-SNAPSHOT.jar)
./gradlew build

# Запуск
java -jar build/libs/gitlab-stats-1.0-SNAPSHOT.jar --url=<gitlab-url> --token=<private-token> --actions=<path-to-actions.json>

# Запуск напрямую через Gradle (для разработки)
./gradlew run --args="--url=<gitlab-url> --token=<private-token> --actions=<path-to-actions.json>"
```

### Аргументы командной строки

| Аргумент | Сокращение | Описание |
|----------|------------|----------|
| `--url` | `-u` | Хост GitLab-инстанса `host[:port]` (обязательно). Схема `https://` необязательна и срезается; креды и путь/query не поддерживаются — токен передаётся отдельно через `--token` |
| `--token` | `-t` | Private token для авторизации (обязательно) |
| `--actions` | `-a` | Путь к JSON файлу с описанием действий (обязательно) |
| `--project_id` | `-pid` | ID проекта |
| `--group_id` | `-gid` | ID группы |

## Архитектура

Проект следует принципам Clean Architecture с тремя основными слоями:

```
src/main/kotlin/com/suenara/gitlabstats/
├── Main.kt                    # Точка входа, регистрация actions
├── RepositoryFactory.kt       # Фабрика репозиториев
├── UseCaseFactory.kt          # Фабрика use cases
├── action/                    # Actions - исполняемые действия
│   ├── Action.kt              # Интерфейс действия
│   └── ActionController.kt    # Регистрация и параллельный запуск действий
├── usecase/                   # Use Cases - бизнес-логика
│   └── html/                  # Общий слой генерации HTML (экранирование, CSS, скрипты)
├── repository/                # Repositories - работа с данными
│   ├── user/                  # UserRepository (local + remote)
│   ├── project/               # ProjectRepository
│   ├── group/                 # GroupRepository
│   ├── mergerequest/          # MergeRequestRepository
│   ├── note/                  # NoteRepository (комментарии MR)
│   ├── event/                 # UserEventRepository
│   └── commit/                # CommitRepository
├── model/                     # Domain models (User, MergeRequest, Note, etc.)
├── network/                   # GitlabApi - HTTP клиент для GitLab REST API v4
├── storage/                   # ObjectBox entities (UserData, ProjectData, GroupData)
└── util/                      # Утилиты
```

### Ключевые компоненты

- **Action** - интерфейс с методом `suspend fun run(declaration: JsonObject)`. Действия регистрируются в `ActionController` в `Main.kt` и запускаются параллельно из JSON конфигурации. Для добавления нового action: создать класс, реализующий `Action`, и зарегистрировать его в `ActionController` в `Main.kt`.
- **GitlabApi** - HTTP клиент для GitLab REST API v4. Возвращает `Request` объекты с автоматическим retry (до 4 физических запросов: первая попытка + 3 повтора) только по transient-сбоям: 429 (с учётом Retry-After, потолок ожидания 5 минут), 5xx, таймауты и сетевые ошибки; прочие 4xx и неожиданные 3xx возвращаются вызывающему без повторов; после исчерпания ретраев 429/5xx/таймаут/сетевая ошибка -> `IOException`; прочие не-200 (4xx кроме 429, неожиданные 3xx) возвращаются вызывающему как есть. Таймаут запроса 120s (захардкожено в `requestTimeout`, не конфиг). Поддерживает пагинацию через утилиты в `ApiUtils.kt`.
- **Repository** - паттерн Repository с разделением на `LocalSource` (ObjectBox кэширование) и `RemoteSource` (API). Не все репозитории имеют локальный источник; `MergeRequestRepository` использует оба: remote для API, local (ObjectBox) для кэша non-opened MR и маркера снимка списка — windowed ALL-запросы (state=all с датами) обслуживаются снимком кэша + дельтой `updated_after` + opened из API.
- **ObjectBox** - NoSQL база данных для кэширования пользователей, проектов и групп. Инициализация через `Box` object. Данные хранятся в директории `gitlab-db/`.
- **UseCase** - бизнес-логика, создаваемая через `UseCaseFactory`. Каждый UseCase работает с одним или несколькими Repository.
- **usecase/html/** - общий слой генерации HTML, используется всеми генераторами отчётов. См. раздел «Общий слой генерации HTML» ниже.

### Общий слой генерации HTML

HTML собирается строковой интерполяцией в генераторах `usecase/Generate*.kt` (их шесть,
причём не все заканчиваются на `Html.kt` — например `GenerateCommonPages.kt` и
`GenerateGamificationReport.kt`). Всё, что нужно более одному генератору, лежит в
`usecase/html/` — иначе правка расходится по шести файлам.

| Файл | Что внутри |
|------|------------|
| `usecase/html/HtmlEscaping.kt` | `escapeHtml`, `escapeJsonForInlineScript` — единственные реализации в проекте |
| `usecase/html/ReportStyles.kt` | общие CSS-блоки, палитра через CSS-переменные (`rootPalette`), `avatarImgCss`, вкладки `TABS_CSS` |
| `usecase/html/ReportScripts.kt` | общий JS (тултипы, сортировка, поиск, вкладки интервалов `INTERVAL_TABS_JS`) |
| `usecase/html/IntervalTabsHtml.kt` | разметка ряда вкладок интервалов + `IntervalTabData`/`intervalDataJs` — JSON-путь для `intervalData`, вручную JS-литерал собирать нельзя (см. KDoc) |
| `usecase/html/AvatarHtml.kt` | загрузка аватарки и инлайн в base64, фолбэк на инициалы |
| `usecase/html/HtmlFormatting.kt` | форматирование значений для вывода |

**Правило: страница должна быть self-contained.** Внешний CDN недоступен, поэтому
никаких сторонних библиотек (Chart.js, D3 и прочих), внешних стилей и шрифтов. Графика
рисуется своим SVG (примеры: `generateRoseChart`, `generateCalendar` в
`GenerateUserStatsHtml.kt`), JS пишется инлайн, картинки вшиваются в base64.

**Не заводить локальные копии** `escapeHtml`/`escapeJsonForInlineScript` в генераторах — брать из
`HtmlEscaping.kt`. Экранирование обязательно для любых данных из GitLab: имена, названия
проектов, тексты комментариев подконтрольны сотрудникам.

**Парсинг GitLab-таймстемпов — только через `util/GitLabTime.parseDateTime`/`parseDate`**
(wall-clock, offset отбрасывается; null при неудаче). Локальные копии парсера не заводить.
Текущие исключения — GetFullUserStats и WriteMergeRequestsToFile — tracked в td-027.

Очередь техдолгов (расшифровка td-номеров): `docs/tech-debt/INDEX.md`.

Исключение по CSV: `escapeCsv` в `WriteFullStatsToFile.kt` и `WriteLeaderboardToFile.kt`
намеренно разные и не объединены — у первого полное экранирование с условным обрамлением
в кавычки, у второго только удвоение кавычек, потому что вызывающий код обрамляет поля
безусловно.

### Зависимости между слоями

```
Main.kt
  └── ActionController (регистрирует Actions)
        └── Action (использует UseCaseFactory)
              └── UseCase (использует RepositoryFactory)
                    └── Repository (использует LocalSource + RemoteSource)
                          └── GitlabApi
```

## Система Actions

Действия описываются в JSON файле (массив) и выполняются параллельно через `concurrentMap`.

### Доступные Actions

#### print_reviewers
Статистика по аппрувам ревьюверов.
```json
{
  "action": "print_reviewers",
  "project": "project-name" | 123,
  "group": "group-name" | ["group1", "group2"] | 5,
  "users": ["username"] | "username" | 384,
  "output": "filename-prefix"
}
```

#### generate_user_stats_report
Комплексный отчет по пользователям в HTML + CSV + JSON (данные для клиентского JS страницы).
```json
{
  "action": "generate_user_stats_report",
  "project": "project-name" | 123,
  "from_date": "2024-03-01",
  "to_date": "2024-03-31",
  "output": "report-filename",
  "exclude_users": ["bot-username"],
  "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],
  "zone_multipliers": [2.0, 1.3, 0.6]
}
```
**Параметры:**
- `from_date`/`to_date` — опциональные границы окна (для ретро-отчётов; тогда отчёт строится по единственному интервалу, ряд вкладок не рендерится). Достаточно любой одной даты, вторая граница остаётся открытой (2000-01-01 / сегодня). Без них данные собираются по шести стандартным интервалам
- `zone_names` — метки зон от лучшей к худшей, число элементов задаёт максимум зон
- `zone_multipliers` — границы зон в долях медианного score команды, от лучшей к худшей (по умолчанию [2.0, 1.3, 0.6]: 2× медианы и выше — первая зона, 1.3× — вторая, 0.6× — третья, ниже — последняя)

**Интервалы внутри страницы:** неделя / месяц (дефолт) / квартал / полугодие / отчётное полугодие (календарные H1/H2) / всё время — как у лидерборда (см. `model/ReportIntervals.kt`). Данные собираются отдельным вызовом GetFullUserStats на каждое окно. CSV пишется для дефолтного интервала («Месяц», для ретро-отчёта — ретро-окно), JSON-артефакт keyed по интервалам: `{ "week": {userId: dto}, ... }`.

#### generate_review_leaderboard
Мотивационный лидерборд по код-ревью с MMORPG-стилем бейджей (17 типов, 5 уровней каждый).
```json
{
  "action": "generate_review_leaderboard",
  "project": "project-name" | 123,
  "from_date": "2024-07-01",
  "to_date": "2024-12-31",
  "output": "review-leaderboard",
  "exclude_users": ["bot-username"],
  "zone_names": ["лидеры", "выше нормы", "в норме", "ниже нормы"],
  "zone_multipliers": [2.0, 1.3, 0.6]
}
```
**Параметры:**
- `from_date`/`to_date` — опциональные границы master-окна (для ретро-отчётов); достаточно любой одной даты, вторая граница остаётся открытой (2000-01-01 / сегодня). Без них данные собираются «за всё время» (сентинел 2000-01-01, чтобы windowed ALL-запрос шёл путём снимок+дельта и не терял opened MR: запрос ALL без дат берёт старый кеш-путь, отдающий только merged)
- `zone_names` — метки зон от лучшей к худшей, число элементов задаёт максимум зон
- `zone_multipliers` — границы зон в долях медианного score команды, от лучшей к худшей (по умолчанию [2.0, 1.3, 0.6]: 2× медианы и выше — первая зона, 1.3× — вторая, 0.6× — третья, ниже — последняя)

**Интервалы внутри страницы:** страница содержит вкладки-срезы — неделя / месяц (дефолт) / квартал / полугодие / отчётное полугодие (календарные H1/H2) / всё время. Срезы считаются серверно фильтрацией dated-списков. При явных `from_date`/`to_date` (ретро, достаточно любой одной) страница содержит единственную вкладку «Период» с запрошенным окном. CSV и `dateRange` реестра = дефолтная вкладка («Месяц», для ретро-отчёта — ретро-окно). Прежний параметр `period` (кванты `day`/`week`/`two-weeks`/`month`) удалён: вкладки «Неделя»/«Месяц» воспроизводят кванты WEEK/MONTH, DAY и TWO_WEEKS выпадают.

**Ключевые файлы:**
- `model/ReviewLeaderboardStats.kt` — модели данных, Badge enum с уровнями
- `usecase/GetReviewLeaderboard.kt` — бизнес-логика сбора статистики
- `usecase/GenerateReviewLeaderboardHtml.kt` — генерация HTML
- `util/GitLabTime.kt` — парсинг GitLab-таймстемпов (wall-clock, offset отбрасывается)
- `util/StreakCalculator.kt` — расчёт streak с учётом выходных
- `util/ZoneClassifier.kt` — классификация по зонам относительно медианы команды

#### generate_gamification_report
Отчёт-игра: XP, уровни, классы разработчиков, квесты и командные достижения.
```json
{
  "action": "generate_gamification_report",
  "project": "project-name" | 123,
  "from_date": "2024-07-01",
  "to_date": "2024-12-31",
  "output": "gamification-report",
  "exclude_users": ["bot-username"],
  "generate_profiles": true
}
```
**Параметры:**
- `from_date`/`to_date` — опциональные границы окна (ретро-отчёт = единственный интервал, ряд вкладок не рендерится); достаточно любой одной даты, вторая граница остаётся открытой. Без них шесть стандартных интервалов
- `exclude_users` — список username для исключения (боты, сервисные аккаунты)
- `generate_profiles` — персональные страницы игроков (только для дефолтного интервала; для ретро-отчёта — ретро-окно), по умолчанию false; пишутся в `reports/$output-profile-<username>.html`, в реестре не регистрируются

Ключевые файлы: `usecase/GenerateGamificationReport.kt`, `usecase/CalculateQuests.kt`, `usecase/CalculateTeamAchievements.kt`, `usecase/CalculateDeveloperXP.kt`.

#### collect_comments_action
Статистика комментариев к MR.
```json
{
  "action": "collect_comments_action",
  "project": "project-name",
  "users": ["user1", "user2"],
  "output": "comments-stats"
}
```

#### collect_mr_stats_action
Статистика merge requests по авторам.
```json
{
  "action": "collect_mr_stats_action",
  "project": "project-name",
  "users": ["user1"],
  "output": "mr-stats"
}
```

#### collect_user_events_action
События пользователей (pushes, merges, etc.).
```json
{
  "action": "collect_user_events_action",
  "users": ["user1"],
  "output": "events"
}
```

#### collect_commit_stats_action
Статистика коммитов.
```json
{
  "action": "collect_commit_stats_action",
  "project": "project-name",
  "users": ["user1"],
  "output": "commit-stats"
}
```

## Система Site Builder

Система для автоматической генерации статического сайта с навигацией по отчётам.

### Компоненты

- **ReportRegistry** — thread-safe хранилище метаданных отчётов (`storage/ReportRegistry.kt`)
- **ReportMetadata** — модель данных отчёта с категориями, датами и проектами (`model/ReportMetadata.kt`)
- **ReportGeneratingAction** — интерфейс для actions, генерирующих отчёты (`action/ReportGeneratingAction.kt`)
- **CrossTeamResult** — модели для кросс-командной агрегации (`model/CrossTeamResult.kt`)

### Actions

#### build_site
Генерация главной страницы сайта (index.html) и справочных страниц.
```json
{
  "action": "build_site",
  "site_title": "Mobile Team Statistics"
}
```
**Параметры:**
- `site_title` — заголовок сайта (опционально, по умолчанию "Team Statistics Portal")

**Выходные файлы:**
- `reports/index.html` — главная страница с навигацией по проектам
- `reports/badges.html` — справочник бейджей (17 типов × 5 уровней)
- `reports/quests.html` — справочник квестов
- `reports/team-achievements.html` — справочник командных достижений

#### aggregate_cross_team_stats
Агрегация статистики по нескольким проектам с генерацией кросс-командного отчёта.
```json
{
  "name": "Cross-Team Stats",
  "action": "aggregate_cross_team_stats",
  "projects": [
    {"id": 32534, "name": "Android App"},
    {"id": 32535, "name": "iOS"}
  ],
  "from_date": "2024-07-01",
  "to_date": "2024-12-31",
  "output": "cross-team-stats",
  "exclude_users": ["bot-username"]
}
```
**Параметры:**
- `projects` — массив проектов с `id` и `name` (обязательно)
- `from_date`, `to_date` — период (опционально, по умолчанию последний месяц)
- `output` — имя файла без расширения
- `exclude_users` — список username для исключения

**Метрики:** агрегированный лидерборд — те же метрики ревьюера, что у `generate_review_leaderboard` (Engagement Score, аппрувы, треды, комменты, Coverage, Diversity, Streak, «До 1-го коммента», «Резолв своих тредов», бейджи) с колонкой «Команда»; per-MR исходные значения пулаются между проектами до медианы. Карточки команд: MRs / Reviews / Аппрувы / Треды / Median Response (медиана «До 1-го коммента» команды) / Quality Score / Бейджи / топ-участник; номинация «Самый быстрый» — по медиане «До 1-го коммента».

**Выходные файлы:**
- `reports/$output.html` — кросс-командный отчёт с агрегированным лидербордом и сравнением команд

### Параметр project_name

Генерирующие отчёты actions поддерживают параметр `project_name` для отображения в навигации:
```json
{
  "action": "generate_user_stats_report",
  "project": 32534,
  "project_name": "Android App",
  ...
}
```
Без `project_name` имя проекта получается из API GitLab.

### Ключевые файлы

- `usecase/GenerateSiteIndex.kt` — генератор index.html
- `usecase/GenerateCommonPages.kt` — генератор справочных страниц
- `usecase/AggregateCrossTeamStats.kt` — бизнес-логика кросс-командной агрегации
- `usecase/GenerateCrossTeamHtml.kt` — генератор HTML для кросс-командных отчётов

## Выходные данные

- **reviewers/** - CSV файлы со статистикой ревьюверов
- **merge_requests/** - CSV файлы с информацией о merge requests
- **reports/** - HTML отчеты и CSV файлы полной статистики
  - `.registry.json` — метаданные всех отчётов (автоматически обновляется)
  - `index.html` — главная страница сайта (если запущен `build_site`)
  - `badges.html`, `quests.html`, `team-achievements.html` — справочники
  - `<output>.json` — данные отчёта в машинночитаемом виде рядом с одноимённым HTML.
    Пишет **только** `generate_user_stats_report`; `generate_review_leaderboard`,
    `aggregate_cross_team_stats` и gamification-отчёт JSON не создают.
    Это **выходной артефакт** для клиентского JS этой же страницы, а не источник для
    расчётов: любые вычисления читают только ObjectBox и GitLab API
- **gitlab-db/** - локальный кэш ObjectBox (пользователи, проекты, группы)

### Структура выходного сайта

```
reports/
├── .registry.json              # Метаданные всех отчётов
├── index.html                  # Главная страница с навигацией
├── badges.html                 # Справочник бейджей (17 типов × 5 уровней)
├── quests.html                 # Справочник квестов
├── team-achievements.html      # Справочник командных достижений
├── android-user-stats-full.html
├── android-user-stats-full.json    # Данные для клиентского JS (только user-stats)
├── android-review-leaderboard-full.html
├── ios-user-stats-full.html
├── ios-user-stats-full.json
└── cross-team-stats.html       # Кросс-командный отчёт
```

## Добавление нового Action

1. Создать класс в `action/`, реализующий интерфейс `Action`:
   ```kotlin
   class MyNewAction(private val useCaseFactory: UseCaseFactory) : Action {
       override val name: String = "my_new_action"
       override suspend fun run(declaration: JsonObject) { ... }
   }
   ```
2. Зарегистрировать action в `ActionController` в `Main.kt`:
   ```kotlin
   actionController.register(MyNewAction(useCaseFactory))
   ```
3. Для новых UseCase - добавить метод в `UseCaseFactory.kt`
4. Для новых Repository - добавить создание в `RepositoryFactory.kt`

## Зависимости

- Kotlin 2.3.20 + JVM 17
- kotlinx-serialization-json 1.10.0 - JSON сериализация
- kotlinx-coroutines-core 1.10.2 - асинхронность
- ObjectBox 5.4.2 - локальное хранилище
- Gradle 8.12
- Java HttpClient - HTTP запросы
