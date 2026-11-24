---
id: td-041
title: "KDoc ссылается на план warm-yawning-kazoo.md, которого нет в репозитории"
module: docs
tags: [cleanup]
priority: "🟢"
found: 2026-11-24
task: "ревью коммита 5f645ce (Track the tech debt queue in the repository)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

13 упоминаний плана `warm-yawning-kazoo.md` (с внутренней нумерацией «priority 1.3» - «3.3»)
стоят в KDoc и комментариях 11 файлов src. План - артефакт authoring-флоу, он лежит вне
репозитория (agent-results), в git его нет. Для читателя клона и любой сессии в worktree
ссылки не раскрываются: ни файл, ни «priority 3.2», который комментарий якобы цитирует.
Прямое нарушение правила repo-references (ссылки на план реализации и его пункты запрещены;
вместо ссылки - суть словами). Ссылки пре-существующие: коммит 5f645ce их не добавлял
и не усиливал - из этого класса в docs/tech-debt вошла только одна ссылка (td-008),
остальные все в src.

## Где

- src/main/kotlin/com/suenara/gitlabstats/action/GenerateGamificationReportAction.kt:65
- src/main/kotlin/com/suenara/gitlabstats/usecase/CalculateDeveloperXP.kt:69
- src/main/kotlin/com/suenara/gitlabstats/usecase/CalculateQuests.kt:33
- src/main/kotlin/com/suenara/gitlabstats/usecase/CalculateTeamAchievements.kt:73
- src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateGamificationReport.kt:39,895
- src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateUserStatsHtml.kt:49
- src/main/kotlin/com/suenara/gitlabstats/usecase/GetFullUserStats.kt:28
- src/main/kotlin/com/suenara/gitlabstats/usecase/InjectReportNavigation.kt:20
- src/main/kotlin/com/suenara/gitlabstats/usecase/html/HtmlEscaping.kt:9
- src/main/kotlin/com/suenara/gitlabstats/usecase/html/ReportScripts.kt:8
- src/main/kotlin/com/suenara/gitlabstats/usecase/html/ReportStyles.kt:9,15

## Предлагаемое решение

В каждом месте убрать указатель на план, оставив требование, которое комментарий
передаёт, словами («plan warm-yawning-kazoo.md, priority 3.2» -> суть требования,
уже написанная рядом, без ссылки). При фиксе чистить весь KDoc-блок или комментарий
целиком, а не только перечисленные строки: часть упоминаний - безымянные «priority N.N»
рядом с именованными (ReportStyles.kt:15, GenerateUserStatsHtml.kt:50) и в перечень
по отдельным строкам не входят. Механическая правка KDoc по всему src -
отдельный коммит, не влезающий в документационные задачи очереди, отсюда запись.

## Риски если не исправить

Каждый читатель клона и каждая новая сессия в worktree ходит по этим ссылкам
в пустоту; правило repo-references остаётся постоянно нарушенным в живом коде.
