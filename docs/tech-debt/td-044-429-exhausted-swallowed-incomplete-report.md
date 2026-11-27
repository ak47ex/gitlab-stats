---
id: td-044
title: Исчерпанный 429/5xx глотается runCatching у per-MR потребителей - отчёт генерируется с неполными данными
module: network
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "review-judge ревью коммита 9895d71 (fix-коммит: KDoc/переименование permits, синхронизация техдолгов)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

При 429 (rate limit) и 5xx запрос делает до MAX_RETRIES=3 повторов. После исчерпания
ретраев `GitlabApi` теперь бросает `IOException` и пишет `L.error` с кодом статуса и URI
запроса (прежде ветка 429 делала `return result`, отдавая ответ 429 вызывающему как
обычное значение, без финального error-лога). Механизм возврата значения устранён, но
исход не устранён.

Потребители вроде `GetFullUserStats` оборачивают вызов в `runCatching { ... }.getOrNull()`:
брошенный `IOException` глотается, MR получает `null`/`emptyList`. Итог: прогон
завершается успешно, exit code 0, отчёт генерируется, но MR
changes/discussions/approvals частично пустые. Неполнота видна только по error-строке в
логе, а сам отчёт выглядит полным - ошибки нет ни в exit code, ни в результате.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt`, `RequestImpl.execute()` - ветки 429 и >=500: после исчерпания ретраев бросают `IOException` и пишут `L.error`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetFullUserStats.kt:93-101` - `runCatching { ... }.getOrNull()`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetReviewLeaderboard.kt:349-355`, `src/main/kotlin/com/suenara/gitlabstats/usecase/AggregateCrossTeamStats.kt:284-290` - те же `runCatching`

## Предлагаемое решение

- Механизм возврата значения и логирование отказа в `GitlabApi` уже сделаны: исчерпанный
  429/5xx больше не отдаётся как значение, отказ виден в логе.
- Остаток задачи - на стороне потребителей: не глотать транспортные/429-исчерпание ошибки
  через `runCatching { ... }.getOrNull()`, а помечать результат как недостоверный
  (degraded), чтобы неполнота отражалась в exit code или явном признаке результата, а не
  только в логе.
- Снижение частоты под 429 (общий cooldown/token-bucket) - см. td-039, здесь не чинится.

## Риски если не исправить

На инстансе с включённым rate-лимитом (или при 429 от прокси/WAF) прогон успешно
завершается, отчёт выглядит полным, но часть per-MR данных пустая. Обнаруживается только
вручную по логу (error/warn-строкам), задним числом.
