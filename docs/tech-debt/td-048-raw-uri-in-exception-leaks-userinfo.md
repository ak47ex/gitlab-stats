---
id: td-048
title: Сырой URI в тексте исключения и логе может вынести userinfo (PAT из --url) и query-параметры в логи CI
module: network
tags: [security]
priority: "🟡"
found: 2026-11-27
task: "review-judge ревью коммита d69b4e3 (откат лимитера 30->10 и IOException при исчерпании ретраев)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

`apiUrl` собирается конкатенацией `"https://$gitlabUrl/api/v4"` без разбора и нормализации
пользовательского значения `--url`. Если оператор передал хост со встроенными кредами в
стиле git clone (`--url oauth2:<PAT>@gitlab.company.com`, штатная для GitLab схема), в URI
появляется userinfo, и приватный токен попадает дословно в текст исключения, стектрейс и
лог CI-джобы. Туда же уходят все query-параметры (`search=<username>`, `author_username` и
т.п. - потенциально PII).

Коммит d69b4e3 добавил два новых места, где в текст исключения интерполируется
`${httpRequest.uri()}` (`GitlabApi.kt:205`, `:211`), а тот же сырой URI уже логируется в
существующем `L.warn` внутри `scheduleRetry` (`GitlabApi.kt` ~180). Коммит не вводит класс
проблемы заново (warn уже логировал URI на каждом ретрае), но расширяет его на путь
исчерпания ретраев.

Токен в штатном режиме живёт только в заголовке `Private-Token` и в URL не попадает, поэтому
утечка требует нестандартного (но реалистичного) значения `--url` с userinfo; близкая
проблема "токен в argv" уже записана в td-043.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:35` - `apiUrl` = `"https://$gitlabUrl/api/v4"` без нормализации
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:205`, `:211` - новые `throw IOException("...: ${httpRequest.uri()}")`
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `scheduleRetry`, `L.warn("...: ${httpRequest.uri()}")`

## Предлагаемое решение

Один хелпер `safeUri()`, который убирает userinfo (`URI` + пересборка без `getUserInfo()`)
и, при желании, оставляет только path и код статуса. Использовать его во всех sinks сразу:
оба новых throw и существующий `L.warn` в `scheduleRetry`. Отдельно - нормализовать
`--url` при разборе аргументов (запретить/отклонить userinfo, требовать host-only).

## Риски если не исправить

Читатель логов/артефактов CI (часто доступ шире, чем к маскируемым переменным) видит PAT,
вшитый в `--url`, в открытом виде - маска CI-переменной на такую строку не срабатывает,
потому что токен пришёл не из CI-переменной. Плюс утечка имён пользователей из query.
