---
id: td-060
title: Параметры запроса в URL не кодируются - поиск с пробелом/спецсимволом падает, причина неотличима от ошибки URL/токена/параметров запроса
module: network
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "review-judge re-review fix-коммита 072d258 (проверка регрессов нормализации --url и полноты санитизации)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Значения query-параметров подставляются в URL без URL-кодирования. `URI.create` на
значении с пробелом, `&`, `+`, `#` или не-ASCII бросает `IllegalArgumentException`.

С коммита 072d258 (нормализация `--url`, санитизация ошибок) `request()` ловит этот
`IllegalArgumentException` и перебрасывает фиксированным сообщением
"Could not build GitLab API request: invalid URL, token or request parameters". Реальная причина
(незакодированный параметр запроса) в сообщении не видна, и оператор, у которого поиск
упал на имени с пробелом, идёт проверять `--token`. Это не регресс по существу (поиск
падал и до фикса), но фикс убрал из текста URL и тем самым замаскировал причину -
а подсказать её нельзя, не починив кодирование.

Путь достижим при штатном вызове: `GetReviewersInfo` передаёт `userNames`, которые могут
быть полными именами с пробелом ("Ivan Petrov") -> `UserRepository.find` ->
`UserRemoteSource.find` -> `GitlabApi.findUsers("search=$query")`.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `GitlabApi.findGroups`, `search=$query` (номера строк не указаны: сдвигаются правками)
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `GitlabApi.findUsers`, `search=$query`
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `GitlabApi.findProjects`, `search=$query`
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRemoteSource.kt` - `Query.asString`: `search=$it`, `author_username=$it` и соседние без кодирования
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `getProjectCommits`/прочие `get*` кладут `ref_name`/`since`/`until` в URL как есть

## Предлагаемое решение

Кодировать каждое значение при склейке query (`URLEncoder.encode(value, UTF_8)`, для
query-компонентов с пробелом как `%20`/`+`) во всех `find*`/`get*` и в `Query.asString`;
либо собирать URI через типизированный билдер. Отдельно сузить `catch` в `request()`:
ловить `IllegalArgumentException` от `header()` (невалидный токен) отдельным сообщением,
а ошибку `URI.create` называть «параметр запроса содержит недопустимый символ», не смешивая
с токеном.

## Риски если не исправить

Поиск пользователя/проекта по имени с пробелом или спецсимволом падает с вводящей в
заблуждение ошибкой "invalid URL, token or request parameters"; диагностика уводит на проверку токена.
