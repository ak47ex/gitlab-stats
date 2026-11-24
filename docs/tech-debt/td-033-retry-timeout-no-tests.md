---
id: td-033
title: Ретрай/таймаут логика GitlabApi не покрыта тестами
module: network
tags: [testing]
priority: "🟠"
found: 2026-11-02
task: "review fix-коммита 9c0abe3 (withTimeout + runInterruptible + catch IOException в GitlabApi)"
status: blocked
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Ретрай-логика RequestImpl.execute() - критический путь CI-джобы (бюджет MAX_RETRIES, ветки TimeoutCancellationException vs IOException vs внешняя отмена, ensureActive) - покрыта только ручной проверкой. В проекте вообще нет src/test и тестовой инфраструктуры. Раунд-1 ревью нашёл в этой логике реальный баг (выброс TimeoutCancellationException наружу ломает изоляцию экшенов) - unit-тест поймал бы его до коммита.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:151-197` - RequestImpl.execute, scheduleRetry

## Предлагаемое решение

Поднять тестовую инфраструктуру (kotlin-test + coroutines-test, mock HttpClient или abstraction seam) и покрыть минимум:
- бюджет ретраев: 3 ретрая, на 4-й неудаче - throw;
- исчерпание таймаутов не бросает CancellationException наружу (регрессия раунда 1);
- внешняя отмена корутины не глотается и не ретраится.

## Риски если не исправить

Регрессии в retry/timeout логике ловятся только в CI-прогоне (часы), следующий рефакторинг сети может молча вернуть режим отказа stuck_or_timeout.

## Блокер

Ждёт решения, зафиксированного в записи: td-033-retry-timeout-no-tests. Вернуться к долгу при появлении триггера из записи (для td-033/td-038 - решение поднять тест-инфраструктуру, разбирать одной задачей; td-034 - рецидив обрывов соседних запросов; td-036 - фича истории выполнения квестов).
