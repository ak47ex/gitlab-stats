# Tech Debt Index

<!-- Формат записи: - [td-NNN](td-NNN-slug.md) ПРИОРИТЕТ `тег` Краткое описание -->
<!-- Записи группируются по модулям проекта. Пустые секции можно удалять. -->
<!-- Закрытые записи: закрытые до включения очереди в git (коммит 5f645ce) были удалены из каталога - их номера в текстах записей (td-003, td-010, td-020 и др.) исторические упоминания без файла; исключение - td-026: закрыта до трекинга, но сохранена в каталоге как архив решения. Закрытые после трекинга - остаются в каталоге как архив решения и в INDEX не вносятся (прецедент td-037). -->
<!-- Служебные поля записи (originSessionId, команда из TEMPLATE) - артефакты authoring-флоу автора очереди, читателю не нужны. -->

## action/

- [td-014](td-014-output-filename-not-validated.md) 🟠 `security` Параметр output из JSON не валидируется - путь к файлу отчёта может уйти за пределы reports/

## usecase/

- [td-001](td-001-csv-fields-unescaped.md) 🟠 `security` Поля username/name/badges в CSV лидерборда квотятся без экранирования кавычек
- [td-002](td-002-csv-formula-injection.md) 🟡 `security` CSV-отчёты не защищены от formula injection при открытии в Excel
- [td-009](td-009-duplicate-format-duration.md) 🟢 `duplication` formatDuration в AggregateCrossTeamStats дублирует общий HtmlFormatting.formatDuration
- [td-011](td-011-csv-actions-unstable-sort.md) 🟡 `reliability` CSV-экшены (commits/comments/mr-stats) сортируют людей без вторичного ключа - порядок зависит от порядка ответа API
- [td-012](td-012-daily-activity-dual-counter.md) 🟡 `reliability` dailyActivity и dailyActivityByType инкрементируются вручную парами - инвариант ничем не защищён
- [td-013](td-013-html-file-path-unescaped-in-index.md) 🟡 `security` htmlFilePath подставляется в href на index.html без экранирования
- [td-015](td-015-nav-injection-failure-modes.md) 🟡 `reliability` Постобработка отчётов не восстанавливается из повреждённых маркеров и не изолирует IO-сбои
- [td-016](td-016-llm-report-skips-nav-injection.md) 🟡 `design` LLM-отчёты выпадают из навигации между отчётами - контракт держится на HTML-разметке
- [td-017](td-017-approval-date-not-per-user.md) 🟡 `reliability` Дата аппрува одна на весь MR - метрики по аппрувам слегка плывут между прогонами
- [td-018](td-018-streak-anchor-inconsistent.md) 🟡 `reliability` Якорь periodEnd для streak считается тремя разными способами в трёх usecase
- [td-019](td-019-monthly-streak-window-truncation.md) 🟢 `reliability` MaxStreakCondition в MONTHLY-квесте срезает streak на границе окна
- [td-027](td-027-remaining-timestamp-parser-copies.md) 🟡 `duplication` Остались локальные копии парсинга GitLab-таймстемпов вне GitLabTime (GetFullUserStats, WriteMergeRequestsToFile)
- [td-028](td-028-leaderboard-zero-builder-entries.md) 🟡 `reliability` GetReviewLeaderboard создаёт zero-score записи ревьюеров вне периода (getUser + пустые строки в ретро-отчётах)
- [td-029](td-029-cross-team-thread-notes-gating.md) 🟢 `design` Асимметрия гейтинга ответов в тредах между ACTS и GetReviewLeaderboard - нужно семантическое решение
- [td-030](td-030-cross-team-default-period-midnight-split.md) 🟢 `reliability` Дефолтные границы кросс-тим периода считаются от двух независимых now() - полночный сдвиг

## usecase/html/

- [td-007](td-007-avatar-fetch-bypasses-repository.md) 🟡 `design` Скачивание аватарок идёт из usecase напрямую через HttpClient, минуя repository и GitlabApi
- [td-008](td-008-tooltip-innerhtml-double-decode.md) 🟡 `security` Общий тултип-скрипт вставляет data-tooltip через innerHTML - escapeHtml там не защищает

## repository/

- [td-038](td-038-mr-cache-put-if-absent-no-test.md) 🟡 `testing` Инвариант put-if-absent MR-кэша (не перезаписывать changes-записи) не покрыт тестом; тест-инфраструктуры в проекте нет
- [td-046](td-046-getapprovescount-non200-as-zero.md) 🟡 `reliability` getApprovesCount трактует не-200 ответ как 0 одобрений - рейтинг ревьюеров молча обнуляется
- [td-049](td-049-mr-list-cache-not-instance-bound.md) 🟡 `security` Список MR из кэша и маркер снимка ключуются только projectId - смена --url в той же рабочей директории смешивает данные инстансов
- [td-050](td-050-mr-list-repair-marker-race.md) 🟡 `reliability` Repair-путь недекодируемых MR-строк теряет их навсегда, если параллельная дельта заново поставит снятый маркер
- [td-051](td-051-cold-listing-skip-comment.md) 🟢 `cleanup` Комментарий в coldSnapshot утверждает, что пропущенное полным листингом изменение восстановит следующая дельта - неверно
- [td-052](td-052-preserved-changes-read-failure.md) 🟡 `reliability` Сбой чтения previous row в withPreservedChanges неотличим от «строки нет» - молча теряет cached changes, маркер снапшота двигается

## model/

## network/

- [td-033](td-033-retry-timeout-no-tests.md) 🟠 `testing` Ретрай/таймаут логика GitlabApi не покрыта тестами (тест-инфраструктуры в проекте нет)
- [td-034](td-034-h2-interrupt-connection-storm.md) 🟡 `reliability` Прерывание send() на разделяемом HTTP/2-клиенте может ронять соседние запросы (шторм ретраев) - поведение не проверено

- [td-039](td-039-ratelimiter-rps-not-enforced.md) 🟡 `design` RateLimiter не держит hard rps-кап: семафор+delay дают только конкурентность ~permits/(rtt+delay), не rps
- [td-040](td-040-api-response-body-unbounded.md) 🟡 `reliability` Тело HTTP-ответа читается ofString() в память без потолка - аномальный ответ роняет прогон OOM
- [td-044](td-044-429-exhausted-swallowed-incomplete-report.md) 🟡 `reliability` Исчерпанный 429/5xx глотается runCatching у per-MR потребителей - отчёт генерируется с неполными per-MR данными
- [td-045](td-045-public-execute-bypasses-retries.md) 🟢 `reliability` Публичный GitlabApi.execute(Request) минует ретраи, лимитер и счётчик попыток (вызовов пока нет)
- [td-047](td-047-permits-10-cold-run-exceeds-ci-limit.md) 🟡 `performance` Откат лимитера к 10 пермитам возвращает ~20 req/s и холодный прогон ~5.4ч при 5-часовом лимите CI
- [td-048](td-048-raw-uri-in-exception-leaks-userinfo.md) 🟡 `security` Сырой URI в тексте исключения и логе может вынести userinfo (PAT из --url) и query-параметры в логи CI

## storage/

- [td-004](td-004-mr-cache-no-indexes.md) 🟡 `performance` Нет индексов на полях запросов MR-кэша, чтение растёт линейно с базой
- [td-005](td-005-mr-storage-duplication.md) 🟡 `duplication` MergeRequestData и MergeRequestCache хранят один MR дважды
- [td-036](td-036-dead-xp-quest-entities.md) 🟡 `cleanup` DeveloperXPData/UserQuestData без точек доступа после c6307cb; удержаны «на будущее» (обоснование в KDoc CalculateQuests)

## util/

- [td-042](td-042-response-body-fragment-logged.md) 🟡 `security` Фрагмент тела ответа GitLab (400 симв.) пишется в CI-лог при ошибке разбора - персональные данные в долгоживущем логе

## Корневой уровень / инфра

- [td-041](td-041-kdoc-plan-refs-unresolvable.md) 🟢 `cleanup` KDoc ссылается на план warm-yawning-kazoo.md вне репозитория (13 упоминаний, приоритеты 1.3-3.3) - не раскрывается ни в клоне, ни в worktree
- [td-043](td-043-token-in-argv.md) 🟡 `security` Приватный токен GitLab передаётся аргументом командной строки - виден в argv/ps на всё время прогона
- [td-053](td-053-gitlab-db-not-gitignored.md) 🟡 `security` Каталог gitlab-db (LMDB-кэш с MR-данными) untracked в корне и не покрыт .gitignore - `git add -A` утащит базу в историю
