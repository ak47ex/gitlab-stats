---
id: td-030
title: Дефолтные границы кросс-тим периода считаются от двух независимых now()
module: usecase
tags: [reliability]
priority: "🟢"
found: 2026-10-25
task: "review коммита 5a85a9a (закрытие td-020..025); находка logic-ревьюера"
status: open
originSessionId: "287477f7-540a-433e-8ba4-a1503adcc892"
---

## Проблема

Дефолт кросс-тим периода: `fromDate ?: LocalDate.now().minusMonths(1)` и `toDate ?: LocalDate.now()` — два независимых вызова now(). При запуске ровно в полночь periodStart и periodEnd посчитаются от разных дней. Тот же класс проблемы, что закрывал td-025 для GetReviewLeaderboard (инъекция today в windowsFor), но здесь остался. Пре-существующее, вне диффа 5a85a9a.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/AggregateCrossTeamStats.kt:44-45`

## Предлагаемое решение

`val today = LocalDate.now()` один раз в начале execute и оба дефолта от него (`today.minusMonths(1)` / `today`); при желании — injectable today параметром метода для тестируемости, паттерном td-025.

## Риски если не исправить

Раз в полночь — редкий сдвиг границы периода на день; практически незаметно, но тот же баг-класс уже считался достойным фикса в td-025.
