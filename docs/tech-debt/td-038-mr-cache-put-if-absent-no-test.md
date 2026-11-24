---
id: td-038
title: Инвариант put-if-absent MR-кэша не покрыт тестом
module: repository
tags: [testing]
priority: "🟡"
found: 2026-11-24
task: "re-review fix-коммита 2a89ffe (Read cache keys without materializing entities), ветка objectbox-tx-leaks"
status: blocked
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

putMrsToCacheIfAbsent — единственная содержательная гарантия батч-кэширования MR: повторный
вызов не перезаписывает записи, закэшированные с changes-данными через putMrToCache (opened MR).
Логика двухфазная (read-tx префильтр по compositeKey, затем write-tx с re-check существующих
ключей), и ни один из этих путей не покрыт тестом: в проекте нет тест-инфраструктуры вообще
(каталога src/test нет, см. td-033). Регресс в re-check или в property-запросе existingKeys
молча перезапишет changes-кэш opened MR более бедными данными без changes.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt` — putMrsToCacheIfAbsent, existingKeys
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRepository.kt` — cacheMergeRequests (фильтр opened MR)

## Предлагаемое решение

Unit-тест на временной ObjectBox store: (1) putMrsToCacheIfAbsent кладёт только отсутствующие
ключи; (2) существующая запись не перезаписывается (значение после повторного вызова то же);
(3) конкурентный сценарий re-check внутри write-tx. Требует поднять тест-инфраструктуру
(JUnit + временный BoxStore в build.gradle.kts) — общего блока с td-033.

## Риски если не исправить

Тихая перезапись MR-кэша с changes-данными при рефакторинге батч-пути; деградация отчётов
по opened MR без сигнала.

## Блокер

Ждёт решения, зафиксированного в записи: td-038-mr-cache-put-if-absent-no-test. Вернуться к долгу при появлении триггера из записи (для td-033/td-038 - решение поднять тест-инфраструктуру, разбирать одной задачей; td-034 - рецидив обрывов соседних запросов; td-036 - фича истории выполнения квестов).
