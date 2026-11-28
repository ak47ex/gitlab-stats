# GitLab Stats

CLI-утилита на Kotlin для сбора статистики из GitLab API. Позволяет получать информацию о ревьюверах, merge requests, комментариях и генерировать отчёты в CSV и HTML форматах.

## Требования

- JVM 17+
- Kotlin 2.3.20

## Сборка

```bash
# Сборка fat JAR
./gradlew build

# JAR файл будет доступен по пути:
# build/libs/gitlab-stats-1.0-SNAPSHOT.jar
```

## Запуск

```bash
java -jar build/libs/gitlab-stats-1.0-SNAPSHOT.jar \
  --url=<gitlab-url> \
  --token=<private-token> \
  --actions=<path-to-actions.json>
```

### Аргументы командной строки

| Аргумент | Сокращение | Описание |
|----------|------------|----------|
| `--url` | `-u` | Хост GitLab-инстанса `host[:port]` (обязательно). Схема `https://` необязательна и срезается; креды и путь/query не поддерживаются — токен передаётся отдельно через `--token` |
| `--token` | `-t` | Private token для авторизации (обязательно) |
| `--actions` | `-a` | Путь к JSON файлу с описанием действий (обязательно) |
| `--project_id` | `-pid` | ID проекта |
| `--group_id` | `-gid` | ID группы |

## Конфигурация (actions.json)

Действия описываются в JSON файле в виде массива и выполняются параллельно.

Пример `actions.json`:

```json
[
  {
    "name": "Team Report",
    "action": "generate_user_stats_report",
    "project": "my-project",
    "output": "team-report"
  },
  {
    "name": "Reviewers Stats",
    "action": "print_reviewers",
    "project": "my-project",
    "group": ["backend-team"],
    "output": "reviewers"
  }
]
```

## Доступные Actions

### generate_user_stats_report

Комплексный отчёт по пользователям в HTML + CSV. Включает статистику MR, тредов, комментариев, аппрувов, среднее время жизни MR, количество изменённых файлов.

```json
{
  "action": "generate_user_stats_report",
  "project": "project-name" | 123,
  "output": "report-filename",
  "exclude_users": ["bot-username", "service-account"]
}
```

**Параметры:**
- `project` — имя или ID проекта (обязательно)
- `from_date`, `to_date` — опциональное окно для ретро-отчёта (тогда отчёт строится по единственному интервалу, ряд вкладок не рендерится, окно видно в подзаголовке); достаточно любой одной даты, вторая граница остаётся открытой (2000-01-01 / сегодня). Без дат отчёт строится по шести интервалам
- `output` — имя файла без расширения (по умолчанию `user-stats-report`)
- `exclude_users` — список username для исключения (боты, сервисные аккаунты)

**Интервалы внутри страницы:** неделя / месяц (дефолт) / квартал / полугодие / отчётное полугодие (календарные H1/H2) / всё время. CSV-сводка пишется для дефолтного интервала («Месяц», для ретро-отчёта — ретро-окно), JSON-артефакт (`reports/<output>.json`) содержит данные по каждому интервалу.

### generate_review_leaderboard

Мотивационный лидерборд по код-ревью с MMORPG-стилем бейджей. Генерирует HTML отчёт с вкладками-интервалами и CSV сводку.

```json
{
  "action": "generate_review_leaderboard",
  "project": "project-name" | 123,
  "output": "review-leaderboard",
  "exclude_users": ["bot-username"]
}
```

**Параметры:**
- `project` — имя или ID проекта (обязательно)
- `from_date`, `to_date` — опциональные границы сбора данных (для ретро-отчётов); достаточно любой одной даты, вторая граница остаётся открытой (2000-01-01 / сегодня). Без них данные собираются «за всё время»
- `output` — имя файла без расширения
- `exclude_users` — список username для исключения

**Интервалы внутри страницы:** неделя / месяц (дефолт) / квартал / полугодие / отчётное полугодие (календарные H1/H2) / всё время. Прежний параметр `period` удалён: вкладки «Неделя»/«Месяц» воспроизводят кванты WEEK/MONTH. При явных `from_date`/`to_date` (достаточно любой одной) страница содержит единственную вкладку «Период» с запрошенным окном. CSV и `dateRange` реестра = дефолтная вкладка («Месяц», для ретро-отчёта — ретро-окно).

**Метрики:**
| Метрика | Описание |
|---------|----------|
| **Engagement Score** | `approves×1 + threads×3 + comments×1` |
| **MR Coverage** | Процент MR, где ревьювер был активен |
| **Author Diversity** | Процент уникальных авторов, которых ревьювили |
| **Review Quality** | Тредов на один аппрув |
| **Streak** | Дней подряд с активностью (выходные не прерывают) |
| **До 1-го коммента** | Медиана от открытия MR до первого комментария ревьюера (тред, одиночный коммент или ответ в чужом треде) |
| **Резолв своих тредов** | Медиана от последнего чужого комментария в треде до резолва (только треды, зарезолвленные самим автором) |

**Бейджи (17 типов, 5 уровней каждый):**
- 🛡️ **Страж качества** — тредов на аппрув
- 🔍 **Охотник за MR** — MR Coverage
- 🤝 **Командный игрок** — Author Diversity
- 🔥 **Streak мастер** — дней подряд
- ⚡ **Скоростной ревьювер** — медиана времени до первого коммента
- 📚 **Наставник** — развёрнутые комментарии (≥150 символов)
- ✅ **Машина аппрувов** — количество аппрувов
- 💬 **Инициатор дискуссий** — количество тредов
- 📝 **Комментатор** — количество комментариев
- ⭐ **Чемпион вовлечённости** — Engagement Score
- 🦉 **Ночная сова** — активность после 22:00
- 💎 **Перфекционист** — соотношение тредов к комментариям
- 👻 **Призрак ревью** — много аппрувов, мало комментариев
- 🏃 **Марафонец** — время между первым и последним комментом
- 📦 **Коллекционер MR** — уникальных MR с активностью
- 🐱 **Любопытный кот** — diversity × coverage
- 🔪 **Швейцарский нож** — баланс между аппрувами, тредами, комментариями

**Выходные файлы:**
- `reports/<output>.html` — интерактивный HTML отчёт
- `summary/<date> <output>.csv` — CSV сводка (дефолтная вкладка «Месяц»; для ретро-отчёта — ретро-окно)

### generate_gamification_report

Отчёт-игра: XP, уровни, классы разработчиков, квесты и командные достижения.

```json
{
  "action": "generate_gamification_report",
  "project": "project-name" | 123,
  "output": "gamification-report",
  "exclude_users": ["bot-username"],
  "generate_profiles": true
}
```

**Параметры:**
- `project` — имя или ID проекта (обязательно)
- `from_date`, `to_date` — опциональное окно для ретро-отчёта (единственный интервал, ряд вкладок не рендерится); достаточно любой одной даты, вторая граница остаётся открытой. Без них шесть стандартных интервалов (как у лидерборда)
- `output` — имя файла без расширения
- `exclude_users` — список username для исключения
- `generate_profiles` — генерировать персональные страницы игроков (только для дефолтного интервала; для ретро-отчёта — ретро-окно), по умолчанию false

**Выходные файлы:**
- `reports/<output>.html` — интерактивный HTML отчёт
- `reports/<output>-profile-<username>.html` — страницы игроков (при `generate_profiles`, только дефолтный интервал — для ретро-отчёта ретро-окно; в навигацию сайта не регистрируются, ссылки идут из карточек игроков)

### build_site

Генерация статического сайта с навигацией по всем отчётам. Должен запускаться после всех отчётов.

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

### aggregate_cross_team_stats

Агрегация статистики по нескольким проектам для сравнения команд.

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
- `projects` — массив объектов с `id` (ID проекта) и `name` (отображаемое имя)
- `from_date`, `to_date` — период (опционально, по умолчанию последний месяц)
- `output` — имя файла без расширения
- `exclude_users` — список username для исключения

**Метрики:** агрегированный лидерборд показывает те же метрики ревьюера, что и `generate_review_leaderboard` (Score = Engagement Score, аппрувы, треды, комменты, MR Coverage, Author Diversity, Streak, «До 1-го коммента», «Резолв своих тредов», бейджи), с колонкой «Команда». Исходные per-MR значения ревьюера объединяются между проектами до взятия медианы, поэтому ревьюер, активный в нескольких проектах, измеряется по всем своим MR сразу. Карточки команд добавляют сравнение: MRs / Reviews / Аппрувы / Треды / Median Response (медиана «До 1-го коммента» по команде) / Quality Score / Бейджи / топ-участник. Номинация «Самый быстрый» считается по медиане «До 1-го коммента».

**Выходные файлы:**
- `reports/<output>.html` — кросс-командный отчёт с агрегированным лидербордом и сравнением команд

### Общий параметр project_name

Все генерирующие отчёты actions поддерживают параметр `project_name` для задания отображаемого имени проекта в навигации:

```json
{
  "action": "generate_user_stats_report",
  "project": 32534,
  "project_name": "Android App",
  ...
}
```

### print_reviewers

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

### collect_mr_stats

Статистика merge requests по авторам (открытые, слитые, закрытые).

```json
{
  "action": "collect_mr_stats",
  "project": "project-name" | 123,
  "from_date": "2024-01-01",
  "to_date": "2024-03-31",
  "users": ["username"],
  "output": "mr-stats"
}
```

### collect_comments

Статистика комментариев к merge requests.

```json
{
  "action": "collect_comments",
  "project": "project-name" | 123,
  "from_date": "2024-03-01",
  "to_date": "2024-03-31",
  "users": ["username"],
  "output": "comments-stats"
}
```

### collect_user_events

События пользователя (pushes, merges, comments и т.д.).

```json
{
  "action": "collect_user_events",
  "user": "username" | 123,
  "from_date": "2024-03-01",
  "to_date": "2024-03-31",
  "action_type": "commented",
  "target_type": "MergeRequest",
  "output": "events"
}
```

### collect_commit_stats

Статистика коммитов с подсчётом additions/deletions.

```json
{
  "action": "collect_commit_stats",
  "project": "project-name" | 123,
  "from_date": "2024-03-01",
  "to_date": "2024-03-31",
  "author_email": "user@email.com",
  "output": "commit-stats"
}
```

## Архитектура

Проект следует принципам Clean Architecture:

```
src/main/kotlin/com/suenara/gitlabstats/
├── Main.kt                    # Точка входа
├── action/                    # Actions - исполняемые действия
├── usecase/                   # Use Cases - бизнес-логика
├── repository/                # Repositories - работа с данными
│   ├── user/                  # UserRepository
│   ├── project/               # ProjectRepository
│   ├── group/                 # GroupRepository
│   ├── mergerequest/          # MergeRequestRepository
│   ├── note/                  # NoteRepository
│   ├── event/                 # UserEventRepository
│   └── commit/                # CommitRepository
├── model/                     # Domain models
├── network/                   # GitlabApi - HTTP клиент
├── storage/                   # ObjectBox хранилище
└── util/                      # Утилиты
```

### Ключевые компоненты

- **Action** — интерфейс для выполнения действий, запускаются параллельно из JSON конфигурации
- **GitlabApi** — HTTP клиент для GitLab REST API v4 с автоповтором запросов
- **Repository** — паттерн Repository с локальным (ObjectBox) и удалённым (API) источниками
- **ObjectBox** — NoSQL база для кэширования пользователей, проектов и групп

## Выходные данные

- **reviewers/** — CSV файлы со статистикой ревьюверов
- **merge_requests/** — CSV файлы с информацией о merge requests
- **reports/** — HTML отчёты и CSV файлы полной статистики
  - `.registry.json` — метаданные всех отчётов
  - `index.html` — главная страница сайта (если запущен `build_site`)
  - `badges.html`, `quests.html`, `team-achievements.html` — справочники

### Структура выходного сайта

```
reports/
├── .registry.json              # Метаданные всех отчётов
├── index.html                  # Главная страница с навигацией
├── badges.html                 # Справочник бейджей (17 типов × 5 уровней)
├── quests.html                 # Справочник квестов
├── team-achievements.html      # Справочник командных достижений
├── android-user-stats-full.html
├── android-review-leaderboard-full.html
├── ios-user-stats-full.html
└── cross-team-stats.html       # Кросс-командный отчёт
```

## Автоматическая генерация отчётов

Используйте скрипт `generate-monthly-report.sh` для автоматической генерации отчётов за последний месяц:

```bash
./generate-monthly-report.sh --url https://gitlab.company.com --token glpat-xxxxx
```

Скрипт автоматически:
- Рассчитывает период последнего полного месяца
- Подставляет текущую дату
- Генерирует отчёты и сайт
- Выводит путь к `reports/index.html` для просмотра

Формат CSV для ревьюверов:
```
position,position change,reviewed,reviewed change,username,name
1,-,150,+5,john.doe,John Doe
2,↑1,142,+12,jane.smith,Jane Smith
```

## Зависимости

- Kotlin 2.3.20 + JVM 17
- kotlinx-serialization-json 1.10.0
- kotlinx-coroutines-core 1.10.2
- ObjectBox 5.4.2
- Java HttpClient
