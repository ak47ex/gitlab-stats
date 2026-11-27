---
id: td-051
title: Комментарий в coldSnapshot утверждает, что пропущенное полным листингом изменение восстановит следующая дельта - это неверно
module: repository
tags: [cleanup]
priority: "🟢"
found: 2026-11-27
task: "ревью fix-коммита dcf4c69 (C2 - cache-hit для windowed ALL-списков MR)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Комментарий у вызова `refreshMrsFromList(all, skipUnchangedRows = true)` в `coldSnapshot`
обосновывает пропуск строк тем, что "a change it skips is recovered by the next delta".
Это неверно и противоречит KDoc `refreshMrsFromList` в `MergeRequestLocalSource.kt`, который
после предыдущего fix-коммита говорит обратное: "Skipping is safe only because needsUpdate
applies exactly that gate, so the row already holds this MR's content; loosen that comparison
and a skipped change is lost for good".

По коду: гейт `needsUpdate` пропускает строку только когда её состояние совпадает и
`updatedAt <= cachedAt - CLOCK_TOLERANCE_MS`, то есть строка уже держит актуальное
содержимое MR. Значит "изменение", которое листинг пропустил бы, не существует: любое
реальное изменение (updatedAt новее порога) заставляет `needsUpdate` перезаписать строку.
А если бы сравнение ослабили, пропущенное изменение именно терялось бы навсегда: следующая
дельта ищет от `marker - DELTA_OVERLAP_MS`, а `marker` - старт того же листинга, и
`DELTA_OVERLAP_MS == CLOCK_TOLERANCE_MS == 1h`, поэтому MR, обновлённый раньше окна дельты,
дельта не вернёт.

Правильное обоснование пропуска - не "дельта догонит", а "строка уже содержит этот MR"
(её `cachedAt` позже `updatedAt` минимум на допуск).

## Где

- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRepository.kt:261-263`
  - комментарий в `coldSnapshot` (введён коммитом f365fbf, коммит dcf4c69 его не трогал)

## Предлагаемое решение

Поправить только комментарий: убрать "a change it skips is recovered by the next delta" и
назвать реальную причину - пропускается строка, записанная в кэш позже последнего
обновления MR (на допуск `CLOCK_TOLERANCE_MS`), поэтому её содержимое актуально. Код не
менять.

## Риски если не исправить

Ложное обоснование вводит в заблуждение: читатель поверит, что пропуск строк подстрахован
дельтой, хотя подстраховки нет и ослабление гейта `needsUpdate` (например, при снижении
`CLOCK_TOLERANCE_MS`) тихо потеряет изменение навсегда - ровно то, от чего предостерегает
KDoc рядом.
