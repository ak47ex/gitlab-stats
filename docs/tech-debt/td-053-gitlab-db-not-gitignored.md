---
id: td-053
title: Каталог gitlab-db (LMDB-кэш с MR-данными) существует untracked в корне и не покрыт .gitignore
module: инфра
tags: [security]
priority: "🟡"
found: 2026-11-27
task: "Fix-коммит: обёртка bare Box.get в callInReadTx в withPreservedChanges (MergeRequestLocalSource)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

ObjectBox хранит кэш MR в LMDB-базе `gitlab-db/` в рабочем каталоге репозитория
(`Box.kt` `.name("gitlab-db")`). В основном дереве этот каталог реально лежит как untracked
(`?? gitlab-db/`), а `.gitignore` не содержит ни одной записи про него. При `git add -A` /
`git add .` база со всеми закэшированными MR уйдёт в историю: полный JSON MR (заголовки,
описания, имена авторов/ревьюверов, содержимое диффов). При push - за пределы машины.

Находка pre-existing: коммит ecbe320 её не вводит и не усугубляет (меняет только способ
чтения той же строки), но она относится к тому самому хранилищу, которое коммит трогает.

## Где

- `.gitignore` (в ревизии нет записи про `gitlab-db`)
- `src/main/kotlin/com/suenara/gitlabstats/storage/Box.kt:31` - `.name("gitlab-db")`
- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestCache.kt:21` - `var mrJson: String`

## Предлагаемое решение

Добавить `gitlab-db/` (при желании `gitlab-db*`) в `.gitignore`; проверить, что база никогда
не попадала в историю: `git log --all -- gitlab-db`. Для усиления - хранить кэш вне рабочего
каталога репозитория.

## Риски если не исправить

Промах `git add -A` утащит корпоративные описания MR, имена сотрудников и диффы (могущие
содержать секреты) в историю git и на remote.
