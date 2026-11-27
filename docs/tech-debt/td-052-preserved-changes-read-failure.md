---
id: td-052
title: Сбой чтения previous row в withPreservedChanges неотличим от «строки нет» - молча теряет cached changes
module: repository
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "Fix-коммит: обёртка bare Box.get в callInReadTx в withPreservedChanges (MergeRequestLocalSource)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

`withPreservedChanges` ловит `catch (e: Exception)` вокруг чтения предыдущей строки и трактует
любой сбой как «предыдущей строки нет» - возвращает входящий MR без перенесённых
`changes`/`changesCount`. Обёртка в `store.callInReadTx` (коммит ecbe320) расширила набор
сбоев, попадающих в этот catch: теперь сюда доходят и сбои начала/закрытия read-транзакции,
не только сбой самого `get`. При транзиентном сбое БД вызывающий `refreshBatch` получает MR
без `changes`, кодирует его и перезаписывает строку (если `cachedAt` не сдвинулся).
`allPersisted` при этом остаётся `true`, маркер снапшота двигается вперёд - и следующий delta
этот MR уже не вернёт. Потеря закрепляется, а маскируется под успех.

Дизайн «любой сбой = строка чинится» описан в KDoc метода («A missing or undecodable
previous row yields the incoming MR as is - the row is being repaired»), то есть это
намеренное поведение, а не случайная ошибка. Проблема - в неразличении транспортного сбоя
и отсутствия строки.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt` - try/catch вокруг `store.callInReadTx` в `withPreservedChanges` (номера строк не указаны: сдвигаются правками)
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt` - цикл кодирования в `refreshBatch` добавляет MR в `updates`
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt` - `store.callInTx` в конце `refreshBatch` не выставляет `allPersisted=false` для такого случая, маркер двигается

## Предлагаемое решение

Различить два исхода: «rows отсутствует/не декодируется» (штатный repair) и «транспортный
сбой чтения» (не трогать строку на этом прогоне). На сбой возвращать признак неуспеха,
чтобы `refreshBatch` выставил `allPersisted=false` и не двигал маркер снапшота; строку
обновит следующий прогон. Это меняет контракт `withPreservedChanges`/`refreshBatch` и
заслуживает отдельного коммита с тестом.

## Риски если не исправить

Редкий транзиентный сбой БД (например DbException при нехватке readers или ошибка закрытия
транзакции) молча стирает кэш `changes` затронутых MR; из-за сдвинутого маркера потеря не
самовосстанавливается до следующего обновления MR на стороне GitLab.
