# GitLab Stats

CLI-утилита на Kotlin для сбора статистики из GitLab API. Позволяет получать информацию о ревьюверах, merge requests, комментариях и генерировать отчёты в CSV и HTML форматах.

## Требования

- JVM 17+
- Kotlin 1.9.23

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
| `--url` | `-u` | URL GitLab инстанса (обязательно) |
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
    "name": "Monthly Report",
    "action": "generate_user_stats_report",
    "project": "my-project",
    "from_date": "2024-03-01",
    "to_date": "2024-03-31",
    "output": "march-report"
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
  "from_date": "2024-03-01",
  "to_date": "2024-03-31",
  "output": "report-filename",
  "exclude_users": ["bot-username", "service-account"]
}
```

**Параметры:**
- `project` — имя или ID проекта (обязательно)
- `from_date`, `to_date` — период в формате ISO (опционально)
- `output` — имя файла без расширения (по умолчанию `user-stats-report`)
- `exclude_users` — список username для исключения (боты, сервисные аккаунты)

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

Формат CSV для ревьюверов:
```
position,position change,reviewed,reviewed change,username,name
1,-,150,+5,john.doe,John Doe
2,↑1,142,+12,jane.smith,Jane Smith
```

## Зависимости

- Kotlin 1.9.23 + JVM 17
- kotlinx-serialization-json 1.5.0
- kotlinx-coroutines-core 1.7.0-Beta
- ObjectBox 3.5.1
- Java HttpClient
