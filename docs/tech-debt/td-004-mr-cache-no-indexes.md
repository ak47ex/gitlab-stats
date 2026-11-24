---
id: td-004
title: Нет индексов на полях запросов MR-кэша, чтение растёт линейно с базой
module: storage
tags: [performance]
priority: "🟡"
found: 2026-08-04
task: "ревью 55d10cb - поднятие лимита ObjectBox до 8 ГиБ"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

В `MergeRequestData` и `MergeRequestCache` проиндексированы только `@Id` и
`@Unique compositeKey`. Поля, по которым реально строятся запросы - `projectId`, `mrState`
в `MergeRequestCache`, `projectId`, `state`, `iid`, `authorId` в `MergeRequestData` - без
`@Index`, то есть запросы выполняются полным сканом бокса.

Проверено по `objectbox-models/default.json`: property flags индексов (`2080`/`40`)
встречаются только у `@Id` и `compositeKey`.

Пример горячего запроса - `getAllMrsFromCache`, вызывается из
`MergeRequestRepository.kt:234` на каждый отчёт с полным периодом:

```kotlin
mrCacheStore.query(
    MergeRequestCache_.projectId.equal(projectId)
        .and(MergeRequestCache_.mrState.equal(state.name.lowercase()))
).build().find()
```

Само по себе это предсуществующая проблема, коммит 55d10cb её не вносил. Но коммит
сознательно поднимает потолок базы с 1 до 8 ГиБ и рассчитан на многолетний рост кэша
(full-period отчёты начинаются с 2024-07-01, merged MR не вытесняются). То есть теперь
разрешён рост данных в разы при линейной цене чтения - именно те full-period отчёты,
ради которых лимит поднимали, будут читаться медленнее с каждым годом.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestCache.kt:17` - `projectId` без `@Index`
- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestCache.kt` - `mrState` без `@Index`
- `src/main/kotlin/com/suenara/gitlabstats/storage/MergeRequestData.kt:13,16` - `projectId`, `state` без `@Index`
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt:86-106` - `getAllMrsFromCache`, полный скан
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt:241-251` - `getAllByProjectAndState`, полный скан

## Предлагаемое решение

Добавить `@Index` на `projectId` в обеих сущностях, и на `mrState`/`state` если замер
покажет выигрыш. ObjectBox сам перестроит индексы при следующем открытии базы -
миграции руками не нужны, но стоит один раз замерить время `getAllMrsFromCache` на
реальной базе до и после, чтобы не добавлять индексы наугад (индекс сам занимает место,
а это ровно та величина, из-за которой лимит и поднимали).

## Риски если не исправить

Чтение кэша деградирует пропорционально размеру базы. Выгода от кэширования
уменьшается, при разрастании до нескольких ГБ полные сканы на каждый full-period отчёт
могут стать сравнимы по цене с обращением к API - то есть обесценят и кэш, и поднятие
лимита.
