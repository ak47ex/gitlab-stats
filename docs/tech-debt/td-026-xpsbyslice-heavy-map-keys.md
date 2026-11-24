---
id: td-026
title: "xpsBySlice: Map с data-class ключами-тяжеловесами - глубокий hashCode на каждый lookup"
module: usecase
tags: [performance]
priority: "🟢"
found: 2026-10-24
task: "re-review fix-коммита 74b7d3d (resolve-time), раунд 1"
status: closed
originSessionId: "287477f7-540a-433e-8ba4-a1503adcc892"
---

## Проблема

GenerateGamificationReport строит xpsBySlice: Map<GamificationSlice, Map<UserFullStats, DeveloperXP>> через associateWith. Ключи - data-классы с вложенными списками/картами активности (dailyActivity на сотни записей, dated-списки, quests). Каждый insert/lookup платит глубокий hashCode/equals, при 6 слайсах - порядка десятка полных проходов по данным отчёта чисто на хэширование. Семантика ключей фактически identity (getValue по той же ссылке). Абсолютная стоимость - миллисекунды, регрессии нет (per-user map существовал и раньше).

## Где

- src/main/kotlin/com/suenara/gitlabstats/usecase/GenerateGamificationReport.kt:49-51, 68, 121

## Предлагаемое решение

Ключ по лёгкому идентификатору: Map<String/*interval.id*/, Map<Long/*userId*/, DeveloperXP>> или отдельная lookup-структура. Сделать при следующем касании файла.

## Риски если не исправить

Только время генерации на больших отчётах; корректности не касается.

## Решение

Отклонено пользователем (2026-10-25): не чинить — абсолютная стоимость миллисекунды, регрессии нет. Запись закрывается без исправления; при следующем касании GenerateGamificationReport можно применить Предлагаемое решение по ситуации.
