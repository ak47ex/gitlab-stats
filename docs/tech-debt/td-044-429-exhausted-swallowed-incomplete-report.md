---
id: td-044
title: 429 после исчерпания ретраев возвращается значением и глотается потребителями - отчёт генерируется с неполными данными
module: network
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "review-judge ревью коммита 9895d71 (fix-коммит: KDoc/переименование permits, синхронизация техдолгов)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

При 429 (rate limit) запрос делает до MAX_RETRIES=3 повторов. После исчерпания
ретраев ветка 429 делает `return result`: ответ с кодом 429 уходит вызывающему как
обычное значение. Финального `L.error` на самой ветке исчерпания нет - в лог попадают
только warn-строки повторов.

Дальше ответ попадает в decode тела, и что именно происходит с ошибкой, зависит от
потребителя. `getWithChanges` и `getApprovalStatus` идут через
`GitlabApi.Request.executeFor()`: при сбое декода он делает `L.warn(t)` и пробрасывает
исходное исключение. `getMrDiscussions` идёт через `pagination` (`util/ApiUtils.kt`),
чей `wrapApiError` логирует `L.error(...)` и бросает `ApiException` (или исходное
исключение, если тело ошибки не распарсилось).

Потребители вроде `GetFullUserStats` оборачивают вызов в `runCatching { ... }.getOrNull()`.
Исключение глотается, MR получает `null`/`emptyList`.
Итог: прогон завершается успешно, отчёт генерируется, но MR changes/discussions/approvals
частично пустые. Неполнота видна только по строкам warn/error в логе (error - лишь на пути
discussions), а сам отчёт выглядит полным.

Коммит 9895d71 - текстовый (KDoc/переименование/техдолги), поведение не менял и проблему
не усугубил: она существовала и до него в GitlabApi/потребителях. Отдельно от td-039
(тот про отсутствие hard rps-капа в механизме); здесь речь про обработку Error-ответа и
целостность отчёта.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:184-190` - ветка 429: после исчерпания ретраев `return result` (429 как значение, без финального error-лога)
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetFullUserStats.kt:93-101` - `runCatching { ... }.getOrNull()`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetReviewLeaderboard.kt:351-354`, `src/main/kotlin/com/suenara/gitlabstats/usecase/AggregateCrossTeamStats.kt:286-289` - те же `runCatching`

## Предлагаемое решение

- Не отдавать 429 как значение после исчерпания ретраев: бросать исключение (или помечать
  результат как «недостоверный»), чтобы потребитель не мог принять его за нормальный ответ.
- Как минимум логировать отказ перед `return result` для 429/5xx.
- Снижение частоты под 429 (общий cooldown/token-bucket) - см. td-039, здесь не чинится.

## Риски если не исправить

На инстансе с включённым rate-лимитом (или при 429 от прокси/WAF) прогон успешно
завершается, отчёт выглядит полным, но часть per-MR данных пустая. Обнаруживается только
вручную по логам повторов, задним числом.
