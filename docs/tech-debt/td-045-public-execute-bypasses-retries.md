---
id: td-045
title: Публичный GitlabApi.execute(Request) минует цикл ретраев, лимитер и счётчик физических попыток
module: network
tags: [reliability]
priority: "🟢"
found: 2026-11-27
task: "C1 задачи «увеличение кэш-хита списков MR»: ревью коммита 8c10ef9 (счётчик HTTP-попыток и лог итога)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

У `GitlabApi` два входа исполнения запроса, и они ведут себя по-разному.

`GitlabApi.Request.execute()` (реализация `RequestImpl`) — единственный путь, который
используется в бою: там цикл ретраев (429/5xx/таймауты), `rateLimiter.withLimit` и
инкремент счётчика физических попыток (коммит 8c10ef9).

`GitlabApi.execute(request: Request)` (GitlabApi.kt:147-149) разворачивает `Request`
в `HttpRequest` и зовёт приватный `execute(HttpRequest)` напрямую: один `client.send`,
без ретраев, без пермита лимитера и без инкремента счётчика. Его единственный
потребитель — extension `GitlabApi.executeFor(request)` (GitlabApi.kt:287-292), и сам
этот extension тоже нигде не вызывается (все боевые вызовы `executeFor` — это другая,
member-extension `GitlabApi.Request.executeFor()`, GitlabApi.kt:295).

Сейчас недосчёта нет: у публичного пути нет ни одного вызывающего. Но в коммите 8c10ef9
введён инвариант «каждая физическая попытка посчитана» (комментарий к полю `requestsMade`
и KDoc `requestCount()`), и на этом пути он не выполняется. Как только кто-то возьмёт
естественно выглядящий `api.execute(request)` или `api.executeFor(request)`, запрос
молча потеряет и ретраи (застрянет на первом 429/5xx/таймауте), и учёт в итоговом логе.

Проблема пре-существующая: коммит 8c10ef9 её не добавил и не усугубил, только сделал
заметной (появился счётчик, относительно которого расхождение видно).

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:147-149` — `suspend fun execute(request: Request)` идёт в `execute((request as RequestImpl).httpRequest)`
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:287-292` — extension `GitlabApi.executeFor(request: Request)` использует этот путь; вызовов нет
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:165-234` — `RequestImpl.execute()`: ретраи, лимитер, инкремент счётчика (правильный путь)
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:37-40, 64-67` — инвариант «каждая физическая попытка посчитана»

## Предлагаемое решение

Любой из вариантов, оба меняют поведение только на неиспользуемом пути:

- Делегировать: `suspend fun execute(request: Request): Response = request.execute()` — тогда публичный вход попадает в общий цикл ретраев/лимитера/счётчика.
- Удалить оба мёртвых входа (`GitlabApi.execute(Request)` и extension `GitlabApi.executeFor(request)`), оставив единственный путь `Request.execute()`.

## Риски если не исправить

Пока вызовов нет — риска нет. Появившийся в будущем вызывающий получит незаметную
деградацию: без ретраев (падение на первом transient-сбое) и без учёта в метрике
нагрузки, которая для задач кэш-хита служит опорным числом.
