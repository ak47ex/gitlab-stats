# Tech Debt Index

<!-- Формат записи: - [td-NNN](td-NNN-slug.md) ПРИОРИТЕТ `тег` Краткое описание -->
<!-- Записи группируются по модулям проекта. Пустые секции можно удалять. -->
<!-- Закрытые записи удаляются из каталога и INDEX.md; их содержимое остаётся в git-истории. Номера вроде td-003, td-010, td-020, встречающиеся в текстах оставшихся записей, - исторические упоминания без файла. Исключение - td-026: сохранена в каталоге как архив решения. -->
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
- [td-072](td-072-avatar-report-no-aggregate-budget.md) 🟡 `performance` Аватарки ограничены по одной (10 сек), суммарного бюджета на отчёт нет - N зависших аватаров стоят N x 10 сек
- [td-073](td-073-two-full-exchange-timeout-mechanisms.md) 🟡 `duplication` Полный HTTP-обмен ограничен двумя механизмами: GitlabApi (withTimeout+runInterruptible) и AvatarHtml (sendAsync+future.get+cancel)
- [td-074](td-074-avatar-body-size-unbounded.md) 🟡 `security` Тело аватара читается ofByteArray() без потолка размера - быстрый канал за 10 сек наберёт сотни МБ в память
- [td-075](td-075-avatar-breaker-no-tests.md) 🟡 `testing` Circuit breaker в AvatarHtml (порог/сброс/однократность лога/параллельные вызовы) не покрыт тестами - тест-инфраструктуры в проекте нет

## repository/

- [td-038](td-038-mr-cache-put-if-absent-no-test.md) 🟡 `testing` Инвариант put-if-absent MR-кэша (не перезаписывать changes-записи) не покрыт тестом; тест-инфраструктуры в проекте нет
- [td-049](td-049-mr-list-cache-not-instance-bound.md) 🟡 `security` Список MR из кэша и маркер снимка ключуются только projectId - смена --url в той же рабочей директории смешивает данные инстансов
- [td-050](td-050-mr-list-repair-marker-race.md) 🟡 `reliability` Repair-путь недекодируемых MR-строк теряет их навсегда, если параллельная дельта заново поставит снятый маркер
- [td-052](td-052-preserved-changes-read-failure.md) 🟡 `reliability` Сбой чтения previous row в withPreservedChanges неотличим от «строки нет» - молча теряет cached changes, маркер снапшота двигается

## model/

## network/

- [td-033](td-033-retry-timeout-no-tests.md) 🟠 `testing` Ретрай/таймаут логика GitlabApi не покрыта тестами (тест-инфраструктуры в проекте нет)
- [td-034](td-034-h2-interrupt-connection-storm.md) 🟡 `reliability` Прерывание send() на разделяемом HTTP/2-клиенте может ронять соседние запросы (шторм ретраев) - поведение не проверено

- [td-039](td-039-ratelimiter-rps-not-enforced.md) 🟡 `design` RateLimiter не держит hard rps-кап: семафор+delay дают только конкурентность ~permits/(rtt+delay), не rps
- [td-040](td-040-api-response-body-unbounded.md) 🟡 `reliability` Тело HTTP-ответа читается ofString() в память без потолка - аномальный ответ роняет прогон OOM
- [td-044](td-044-429-exhausted-swallowed-incomplete-report.md) 🟡 `reliability` Исчерпанный 429/5xx глотается runCatching у per-MR потребителей - отчёт генерируется с неполными per-MR данными
- [td-058](td-058-unused-public-execute.md) 🟢 `cleanup` Публичный GitlabApi.execute(Request) и расширение executeFor(request) не имеют вызывающих
- [td-060](td-060-query-params-not-url-encoded.md) 🟡 `reliability` Параметры запроса в URL не кодируются - поиск с пробелом/спецсимволом падает, причина неотличима от ошибки URL/токена/параметров запроса
- [td-062](td-062-url-scheme-silently-upgraded.md) 🟡 `reliability` --url принимает http:// и молча подменяет схему на https; сообщения и доки не говорят, какие схемы срезаются
- [td-064](td-064-ratelimiter-kdoc-vs-dropped-td047.md) 🟡 `reliability` KDoc RateLimiter описывает риск ~5.4ч против 5-часового лимита CI, хотя td-047 удалён как снятый кэш-работой
- [td-065](td-065-barehost-no-tests.md) 🟡 `testing` bareHost (схема/userinfo/path) не покрыт тестами и уже пережил три раунда правок
- [td-066](td-066-ci-hang-cause-unestablished.md) 🟠 `reliability` Причина зависаний CI установлена: 28 потоков в nativeFindUnique на полном скане MR-кэша без индексов, закрыто индексами 71899f6; премис ad6748f ложен, кандидаты RateLimiter и td-034 не проверены

## llm/

- [td-059](td-059-llm-response-body-logged.md) 🟡 `security` LLM-клиенты логируют тело ответа провайдера целиком (может содержать эхо промпта)

## storage/

- [td-070](td-070-iid-index-dataset-dependent.md) 🟡 `performance` Индекс iid односвойственный - выигрыш зависит от числа проектов, составной поиск projectId+iid не поддержан
- [td-005](td-005-mr-storage-duplication.md) 🟡 `duplication` MergeRequestData и MergeRequestCache хранят один MR дважды
- [td-036](td-036-dead-xp-quest-entities.md) 🟡 `cleanup` DeveloperXPData/UserQuestData без точек доступа после c6307cb; удержаны «на будущее» (обоснование в KDoc CalculateQuests)

## Корневой уровень / инфра

- [td-043](td-043-token-in-argv.md) 🟡 `security` Приватный токен GitLab передаётся аргументом командной строки - виден в argv/ps на всё время прогона
- [td-061](td-061-readme-missing-generate-script.md) 🟡 `cleanup` README велит запускать generate-monthly-report.sh, которого нет в репозитории
- [td-063](td-063-td061-record-form-inconsistent.md) 🟢 `cleanup` Запись td-061 выбивается из конвенций очереди - ссылка диапазоном строк и module docs при разделе инфры
- [td-067](td-067-hang-watchdog-dump-budget-no-reset.md) 🟡 `reliability` Бюджет дампов hang-watchdog (maxDumps=3) сбрасывается при возобновлении прогресса, но в пределах одного непрерывного стойла даёт не больше трёх снимков - смена слоя зависания после них остаётся без свежего дампа
- [td-068](td-068-fatjar-size-regression-5-4-2.md) 🟡 `performance` Fat jar вырос вдвое после ObjectBox 5.4.2 из-за непрочищенного Linux-бинарника с debug_info
- [td-069](td-069-no-gradle-dependency-verification.md) 🟡 `security` Нет Gradle dependency verification - нативные артефакты ObjectBox принимаются без проверки контрольных сумм
- [td-071](td-071-objectbox-native-lib-cwd-load.md) 🟠 `security` ObjectBox грузит нативную библиотеку из пути относительно CWD, доверяя только length+mtime - подброшенный файл исполнится; untracking dylib этого вектора не закрывает
