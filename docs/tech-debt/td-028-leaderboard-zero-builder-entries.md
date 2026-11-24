---
id: td-028
title: GetReviewLeaderboard создаёт zero-score записи ревьюеров вне периода
module: usecase
tags: [reliability]
priority: "🟡"
found: 2026-10-25
task: "review коммита 5a85a9a (закрытие td-020..025); находка logic/efficiency ревьюеров"
status: open
originSessionId: "287477f7-540a-433e-8ba4-a1503adcc892"
---

## Проблема

В GetReviewLeaderboard `reviewerStats.getOrPut(...)` выполняется ДО дейт-гейта, а счётчики инкрементятся только внутри него. В ретро-отчёте (to_date в прошлом) ревьюер, чья единственная активность после to_date, получает билдер со всеми нулевыми счётчиками — и всё равно попадает в entries (userRepository.getUser на каждого, включая возможный remote-промах) и в HTML как zero-score строка. Пре-существующее поведение (гейт там был всегда); в AggregateCrossTeamStats то же самое чинится fix'ом этого ревью, здесь осталось как было — симметрию довести.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetReviewLeaderboard.kt:141-147` (individual notes), `:163-167` (thread author — getOrPut нужен ДО гейта из-за selfResolveDelay по дате резолва), `:209-215` (notes in thread)

## Предлагаемое решение

Симметрично фиксу AggregateCrossTeamStats из ревью 5a85a9a: фильтр пустых билдеров перед построением entries/rawMetrics (comments==0 && threads==0 && approves==0 && firstComments.isEmpty() && datedSelfResolveDelays.isEmpty()) + перенос getOrPut внутрь гейта там, где билдер используется только внутри (ветки нот). Ветку thread author не трогать без учёта selfResolveDelay.

## Риски если не исправить

Мусорные zero-score строки в ретро-отчётах лидерборда, лишние remote-вызовы getUser на каждого «пустого» автора.
