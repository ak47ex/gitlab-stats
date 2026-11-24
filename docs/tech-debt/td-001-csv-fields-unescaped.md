---
id: td-001
title: Поля username/name/badges в CSV лидерборда квотятся без экранирования кавычек
module: usecase
tags: [security]
priority: "🟠"
found: 2026-08-04
task: "Ревью fix-коммита ae92a54 (экранирование zone-меток в HTML и CSV)"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

В `WriteLeaderboardToFile.kt` CSV собирается конкатенацией строк, поля оборачиваются в кавычки вручную. Коммит ae92a54 добавил хелпер `escapeCsv` (удвоение внутренних кавычек), но применил его только к колонке «Зона». Соседние поля в том же `appendLine` по-прежнему идут в кавычках без экранирования:

```kotlin
"\"${entry.user.username}\"," +
"\"${entry.user.name}\"," +
...
"\"$badges\"," +
"\"${escapeCsv(zones.getOrElse(index) { "-" })}\""
```

`user.name` и `user.username` приходят из GitLab API и подконтрольны самим сотрудникам — любой может поставить себе отображаемое имя с двойной кавычкой внутри. Такое имя закрывает CSV-поле раньше времени: колонки в строке съезжают, и отчёт, который потом читают на перформанс ревью, показывает чужие числа не в тех колонках. Это тот же класс дефекта, который чинили для zone, просто в соседних полях.

Zone был исправлен потому, что коммит целенаправленно закрывал находку по нему; остальные поля коммит не трогал и не ухудшал — это предсуществующая проблема, замеченная попутно.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteLeaderboardToFile.kt:42` — `entry.user.username` без escapeCsv
- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteLeaderboardToFile.kt:43` — `entry.user.name` без escapeCsv
- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteLeaderboardToFile.kt:54` — `badges` без escapeCsv (сейчас строится из фиксированного набора иконок и текстов бейджей, риск ниже)
- `src/main/kotlin/com/suenara/gitlabstats/usecase/WriteLeaderboardToFile.kt:63-65` — сам хелпер `escapeCsv`

## Предлагаемое решение

1. Минимально: обернуть `username`, `name` и `badges` в тот же `escapeCsv`, что и zone.
2. Лучше: убрать ручное квотирование вообще — сделать хелпер, который сам решает, нужны ли кавычки, и сам их ставит (как уже сделано в `WriteFullStatsToFile.kt:37-43`), и прогонять через него все строковые поля. Заодно исчезнет расхождение двух реализаций `escapeCsv` в соседних файлах.

## Риски если не исправить

Сотрудник с кавычкой в отображаемом имени в GitLab (случайно или намеренно) ломает разметку CSV лидерборда: колонки сдвигаются, цифры в отчёте оказываются приписаны не тем людям. Отчёт используется на перформанс ревью, поэтому тихо испорченные данные дороже обычной поломки формата.
