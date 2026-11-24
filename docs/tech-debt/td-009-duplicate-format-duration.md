---
id: td-009
title: formatDuration в AggregateCrossTeamStats дублирует общий HtmlFormatting.formatDuration
module: usecase
tags: [duplication]
priority: "🟢"
found: 2026-08-04
task: "ревью коммита 85dd775 - вынос общего HTML-слоя из генераторов отчётов"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

`AggregateCrossTeamStats.formatDuration` побайтово совпадает с
`HtmlFormatting.formatDuration`, вынесенным в общий слой коммитом 85dd775 (та же цепочка
`hours < 1 / hours < 24 / else`). Файл не входил в шесть HTML-генераторов, которые были в scope
того коммита, поэтому копия осталась.

Осторожно: третья похожая функция, `WriteLeaderboardToFile.formatDuration:67`, дубликатом
**не является** - у неё другая формула в ветке `hours < 24` (`"${hours}ч ${minutes % 60}м"`
против `"${hours}ч"`), то есть другой контракт. Объединять её с общей нельзя без проверки, где
какой формат ожидается в CSV.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/AggregateCrossTeamStats.kt:505-512` - копия
- `src/main/kotlin/com/suenara/gitlabstats/usecase/html/HtmlFormatting.kt:9-16` - общая версия
- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteLeaderboardToFile.kt:67` - НЕ дубликат, не трогать

## Предлагаемое решение

Заменить приватную функцию в `AggregateCrossTeamStats.kt` на импорт
`HtmlFormatting.formatDuration` и удалить копию. Правка механическая, вывод не меняется.

## Риски если не исправить

Мелочь. Правка формата длительности в общем слое не подхватится кросс-командным отчётом, и
форматы разъедутся между отчётами незаметно.
