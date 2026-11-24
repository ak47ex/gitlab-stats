---
id: td-027
title: Остались локальные копии парсинга GitLab-таймстемпов вне GitLabTime
module: usecase
tags: [duplication]
priority: "🟡"
found: 2026-10-25
task: "review коммита 5a85a9a (закрытие td-020..025); находка architecture/clean-code/docs ревьюеров"
status: open
originSessionId: "287477f7-540a-433e-8ba4-a1503adcc892"
---

## Проблема

td-021 дедуплицировал только три копии (GetReviewLeaderboard, AggregateCrossTeamStats, ReviewerMetrics), но KDoc GitLabTime успел побыть "single app-wide rule", пока в коде остаются свои парсеры того же формата:

- `usecase/GetFullUserStats.kt:71` — свой `isoFormatter = ISO_DATE_TIME` и сырые `LocalDateTime.parse` на строках 215, 308, 357, 370, 377, 386-387. Семантика отказов другая: без try/catch — один плохой timestamp роняет весь прогон (GitLabTime вернул бы null).
- `usecase/WriteMergeRequestsToFile.kt:183` — `ISO_OFFSET_DATE_TIME` (не отбрасывает offset, а учитывает его).
- `repository/mergerequest/MergeRequestLocalSource.kt:379-385` — приватный `parseTimestamp` (LocalDateTime -> UTC -> epoch millis) — отдельная сущность для ObjectBox-хранилища, намеренно НЕ мигрируется: другой выходной тип и instant-семантика. Упомянут в KDoc GitLabTime как осознанное исключение.

Правило «парсинг GitLab-таймстемпов — только через GitLabTime» добавлено в CLAUDE.md (fix этого ревью), но фактические исключения остаются.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetFullUserStats.kt:71,215,308,357,370,377,386-387`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteMergeRequestsToFile.kt:183`
- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt:379` — оставить как есть, задокументировать исключение

## Предлагаемое решение

Мигрировать GetFullUserStats и WriteMergeRequestsToFile на GitLabTime.parseDateTime. Внимание на смену семантики: сырой parse бросает исключение (прогон падает), GitLabTime возвращает null — по каждому call-site решить, что правильнее (строка 308 уже null-safe через try/catch; остальные сейчас валят прогон). После миграции убрать упоминание исключений из KDoc GitLabTime и CLAUDE.md.

## Риски если не исправить

Расползание правила: следующая правка offset-семантики в GitLabTime не доехает до GetFullUserStats/WriteMergeRequestsToFile; прогон GetFullUserStats падает целиком из-за одного malformed-таймстемпа.
