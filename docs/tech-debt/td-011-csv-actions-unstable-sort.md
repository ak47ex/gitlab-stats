---
id: td-011
title: CSV-экшены сортируют людей без вторичного ключа - порядок зависит от порядка ответа API
module: usecase
tags: [reliability]
priority: "🟡"
found: 2026-08-04
task: "ревью коммитов 98aba9d..7045479 (сериализация JSON + стабильная сортировка по td-010)"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

td-010 закрыт для HTML-отчётов: везде, где сортируются люди или команды, добавлен
вторичный ключ по username. Три CSV-экшена остались на `sortedByDescending` по одному
ключу.

Списки строятся из `mutableMapOf` (LinkedHashMap, порядок вставки), а сортировка в Kotlin
стабильная - значит при равной метрике взаимный порядок двух людей равен порядку, в
котором их первый MR/коммит/комментарий пришёл от GitLab API. Это не случайный порядок,
но и не детерминированный: порядок ответа API меняется от прогона к прогону при retry,
изменении пагинации или добавлении новых MR в начало выборки.

Масштаб меньше, чем у td-010: метрики здесь целочисленные счётчики (число коммитов,
комментариев, MR), совпадения у людей встречаются, но CSV читают глазами или грузят в
таблицу, где обычно пересортируют. Тем не менее это ровно та же природа проблемы, и
td-010 прямо предписывал «проверить все места сортировки в отчётах, не только основное».

Отдельно: `CalculateTeamAchievements.getAchievementRanking` (строка 276) сортирует
команды по значению достижения без вторичного ключа и источник у него - `Map` без
гарантий порядка. Сейчас у функции ноль вызовов (мёртвый код), поэтому проблема не
проявляется - но если её начнут использовать, ранжирование будет нестабильным.

## Где

- `usecase/GetCommitStats.kt:57` - `.sortedByDescending { it.commits }`, экшен `collect_commit_stats_action`
- `usecase/GetCommentsStats.kt:61` - `.sortedByDescending { it.commentsCount }`, экшен `collect_comments_action`
- `usecase/GetMrStatsByAuthor.kt:62` - `.sortedByDescending { it.total }`, экшен `collect_mr_stats_action`
- `usecase/CalculateTeamAchievements.kt:276` - `.sortedByDescending { it.second.value }` в `getAchievementRanking`, сейчас без вызовов

## Предлагаемое решение

Добавить вторичный ключ, как уже сделано в 7045479:

```kotlin
// GetCommitStats: у AuthorCommitStats нет user, ключ - email
.sortedWith(compareByDescending<AuthorCommitStats> { it.commits }.thenBy { it.authorEmail })
// GetCommentsStats
.sortedWith(compareByDescending<CommentStats> { it.commentsCount }.thenBy { it.user.username })
// GetMrStatsByAuthor
.sortedWith(compareByDescending<MrAuthorStats> { it.total }.thenBy { it.user.username })
// CalculateTeamAchievements.getAchievementRanking - либо ключ по имени команды, либо удалить функцию как мёртвую
```

Заодно стоит решить судьбу `getAchievementRanking`: если она не нужна - удалить, тогда
одним местом меньше.

## Риски если не исправить

CSV-отчёты нельзя сравнивать диффом между прогонами: строки с равными счётчиками могут
поменяться местами без изменения данных. Это тот же шум, который мешал проверять
изменения генераторов до td-010, только в CSV-ветке.
