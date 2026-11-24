---
id: td-014
title: Параметр output из JSON не валидируется - путь к файлу отчёта может уйти за пределы reports/
module: action
tags: [security]
priority: "🟠"
found: 2026-08-04
task: "ревью коммита 37d0a26 (навигация между отчётами)"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

Все генерирующие отчёты actions читают `output` из JSON-декларации как сырую строку и
передают её дальше как `outputFileName` без проверки формата:

```kotlin
val output = declaration["output"]?.jsonPrimitive?.content ?: "user-stats-report"
```

`ReportMetadata.htmlFilePath` = `"$outputFileName.html"`, и это значение используется как
относительный путь: `File(outputPath, current.htmlFilePath)`. `File(base, child)` не
защищает от `../` в `child`, поэтому `output = "../../../../some/path/config"` резолвится за
пределы `reports/`.

Эксплуатация: контроль над `output` требует доступа к доверенному JSON-конфигу. Но
ограничение слабее, чем кажется на первый взгляд - проверено фактическим прогоном
04.08.2026 с `"output": "../escaped-report"`:

```
reports/            <- ожидаемый каталог, файла здесь нет
escaped-report.html <- создан РЯДОМ с reports/, за его пределами
```

То есть сам генератор отчёта (`File("reports/$fileName.html").writeText(...)`) создаёт
новый файл по traversal-пути, а не только перезаписывает существующий. Постобработка
навигации в этот файл уже не пишет - там добавлена проверка canonical-пути (см. ниже), -
но сам отчёт наружу уже утёк.

Проблема системная (значение `output` не валидируется нигде во всей цепочке), а не внесена
коммитом 37d0a26.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/action/GenerateUserStatsReportAction.kt:52` - чтение `output`
- `src/main/kotlin/com/suenara/gitlabstats/action/GenerateReviewLeaderboardAction.kt:54` - то же
- `src/main/kotlin/com/suenara/gitlabstats/action/GenerateGamificationReportAction.kt:49` - то же
- `src/main/kotlin/com/suenara/gitlabstats/action/GenerateLLMReportAction.kt:57` - то же
- `src/main/kotlin/com/suenara/gitlabstats/action/AggregateCrossTeamStatsAction.kt:67` - то же
- `src/main/kotlin/com/suenara/gitlabstats/model/ReportMetadata.kt:63` - `htmlFilePath` из `outputFileName`
- Запись файлов: `usecase/GenerateUserStatsHtml.kt`, `GenerateReviewLeaderboardHtml.kt`,
  `GenerateCrossTeamHtml.kt`, `GenerateGamificationReport.kt`, `llm/LLMReportGenerator.kt` -
  все делают `File("reports/$fileName.html")` без проверки

## Предлагаемое решение

Валидировать один раз в `ReportRegistry.register(...)` (единая точка, через которую проходят
все отчёты): разрешить только `[A-Za-z0-9._-]+`, отклонять пустое, `/`, `\`, `..`,
control-символы; при нарушении - падать с внятным сообщением, а не молча чинить.

ВАЖНО: регистрация происходит ПОСЛЕ записи файла, поэтому одной валидации в `register`
недостаточно - файл уже создан. Валидировать нужно в момент чтения `output` из декларации
(в actions) либо перед записью в генераторах.

Уже сделано в коммите 37d0a26 (defense-in-depth, не решает корневую причину):
`InjectReportNavigation.injectIntoFile` сверяет, что `file.canonicalFile` остаётся внутри
`File(outputPath).canonicalFile`, иначе отказывается от записи с warn.

Одна и та же валидация закрывает и XSS в `href` (td-013).

## Риски если не исправить

При компрометации или подмене JSON-конфига - создание либо перезапись файла за пределами
`reports/` содержимым HTML-отчёта, с правами процесса. В обычной работе - опечатка со
слэшем в `output` тихо раскладывает отчёты не туда, где их ищет сайт.
