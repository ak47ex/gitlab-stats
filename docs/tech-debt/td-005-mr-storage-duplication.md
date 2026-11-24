---
id: td-005
title: MergeRequestData и MergeRequestCache хранят один MR дважды
module: storage
tags: [duplication, performance]
priority: "🟡"
found: 2026-08-04
task: "ревью 55d10cb - поднятие лимита ObjectBox до 8 ГиБ"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

Один и тот же merge request хранится в базе двумя сущностями:

- `MergeRequestData` - плоские поля: `id`, `projectId`, `iid`, `authorId`, `state`,
  `mergedAt`, `createdAt`, `updatedAt`, `title`, `changesCount`, `locAdded`, `locDeleted`.
- `MergeRequestCache` - ключевые поля (`projectId`, `iid`, `authorId`, `mrState`) плюс
  `mrJson` - весь объект `MergeRequest`, сериализованный в строку, включающий те же поля
  ещё раз.

`MergeRequestLocalSource` пишет обе таблицы отдельными вызовами (`put()` и
`putMrToCache()`/`putMrToCacheIfAbsent()`) и не переиспользует одну для другой. То есть
содержимое MR лежит на диске дважды, причём вторая копия - JSON-блоб, крупнее первой.

Проблема предсуществующая, коммит 55d10cb её не вносил и не усугублял. Но она напрямую
относится к причине этого коммита: дублирование - заметная доля тех 1073725440 байт, из-за
которых пришлось поднимать лимит. Уже была отмечена в td-003 как один из вариантов
решения (пункт 3), выделяю отдельной записью, потому что td-003 закрыт поднятием лимита,
а дублирование осталось.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestData.kt` - плоская копия
- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestCache.kt` - JSON-копия плюс дубли ключевых полей
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt` - обе таблицы пишутся независимо

## Предлагаемое решение

Варианты:

1. Оставить только `MergeRequestCache` с `mrJson` как источник истины, а
   `MergeRequestData` получать парсингом JSON на чтении. Минус - парсинг на каждый
   запрос, но `getAllMrsFromCache` его и так делает.
2. Оставить `MergeRequestData` источником истины, а в `mrJson` хранить только те поля,
   которых нет в плоской схеме.

Перед выбором стоит замерить, какую долю базы реально занимает каждая сущность, - решение
зависит от того, где основной объём.

## Риски если не исправить

Эффективный размер базы примерно вдвое больше необходимого, поэтому поднятый до 8 ГиБ
потолок исчерпается примерно вдвое быстрее, чем мог бы. Плюс два независимых места записи
одного MR - источник расхождений, если одна таблица обновилась, а вторая нет.
