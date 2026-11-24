---
id: td-013
title: htmlFilePath подставляется в href на index.html без экранирования
module: usecase
tags: [security]
priority: "🟡"
found: 2026-08-04
task: "ревью коммита 37d0a26 (навигация между отчётами) - нашли ту же проблему в соседнем коде"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

`ReportMetadata.htmlFilePath` строится как `"$outputFileName.html"`, где `outputFileName` -
сырое значение параметра `output` из JSON-декларации action (например
`GenerateUserStatsReportAction.kt:52`: `declaration["output"]?.jsonPrimitive?.content ?: "user-stats-report"`).
Ни санитизации, ни валидации набора символов по этой цепочке нет.

В `GenerateSiteIndex` это значение подставляется в атрибут `href` без `escapeHtml`, тогда
как все текстовые узлы рядом (`report.name`, `projectName`, `searchText`) экранируются.
Значение с кавычкой (`output` вида `x" onmouseover="...`) обрывает атрибут и позволяет
дописать произвольные HTML-атрибуты - stored XSS на внутреннем портале. Значение вида
`javascript:alert(1)//` даёт клик-эксплуатируемый XSS без ломания кавычек.

Модель угрозы ограничена: JSON-конфиг пишет владелец инструмента. Но `output` легко
испортить случайно (пробел, кавычка при копипасте), а один «грязный» `output` ломает
разметку сразу на всех страницах, где на него ведёт ссылка. Правило самого проекта
(`HtmlEscaping.kt` docstring: «every place that embeds user-controlled text ... must
escape it consistently») здесь нарушено.

Проблема существовала до коммита 37d0a26; в самом коммите аналогичная строка в
`InjectReportNavigation` исправлена, эти три - соседний код, который коммит не усугубил.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateSiteIndex.kt:463` - `<a href="${report.htmlFilePath}" class="nav-report">`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateSiteIndex.kt:479` - `<a href="${report.htmlFilePath}" class="report-card">`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateSiteIndex.kt:506` - `<a href="${report.htmlFilePath}" class="project-report-item" ...>`
- `src/main/kotlin/com/suenara/gitlabstats/model/ReportMetadata.kt:63` - источник `htmlFilePath`

## Предлагаемое решение

Вариант A (точечный): обернуть три подстановки в `escapeHtml(...)`, симметрично тому, как
это уже сделано для текстовых узлов и как исправлено в `InjectReportNavigation`.

Вариант B (системный, предпочтительный): валидировать `outputFileName` один раз - в
`ReportRegistry.register(...)` или при парсинге `output` в actions. Разрешить только
`[A-Za-z0-9._-]+`, отклонять пустое, `/`, `\`, `..`, control-символы. Это закрывает и XSS,
и path traversal (td-014) во всех точках использования сразу, включая будущие.

## Риски если не исправить

Случайно испорченный `output` в конфиге ломает разметку главной страницы (ссылки перестают
работать / съезжает верстка) без явной ошибки при генерации. При компрометации источника
конфига - stored XSS, исполняющийся у каждого сотрудника, открывшего портал.
