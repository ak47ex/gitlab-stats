---
id: td-036
title: Мёртвые сущности DeveloperXPData/UserQuestData удержаны «на будущее» без точки подключения
module: storage
tags: [cleanup]
priority: "🟡"
found: 2026-11-24
task: "re-review fix-коммита c6307cb (Remove dead storage code and narrow interfaces), ветка objectbox-tx-leaks"
status: blocked
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Коммит c6307cb удалил последние Box-аксессоры developerXPStore()/userQuestStore(), и у сущностей
DeveloperXPData/UserQuestData не осталось ни одной точки доступа: Box<DeveloperXPData>/Box<UserQuestData>
в кодовой базе нет, мапперы toEntity/fromEntity в CalculateDeveloperXP.kt ничем не вызываются.
Удержание осознанное — KDoc CalculateQuests.kt обосновывает его будущей фичей «история выполнения
квестов между запусками» (revisit if a future feature needs completion history across runs), но
обоснование живёт в CalculateQuests.kt, а мёртвый код — в storage/ и в схеме objectbox-models/default.json.
Каждый следующий проход fresh-reader'а будет заново флагать эти файлы как dead code.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/storage/DeveloperXPData.kt` — entity без потребителей
- `src/main/kotlin/com/suenara/gitlabstats/storage/UserQuestData.kt` — entity без потребителей
- `src/main/kotlin/com/suenara/gitlabstats/usecase/CalculateDeveloperXP.kt:98-124` — мапперы toEntity/fromEntity, вызовов нет
- `objectbox-models/default.json` — записи обеих сущностей в схеме
- `src/main/kotlin/com/suenara/gitlabstats/usecase/CalculateQuests.kt:45` — KDoc с обоснованием удержания

## Предлагаемое решение

Либо дочистить той же серией (удалить entity-классы, записи из default.json с переносом UID
в retiredEntityUids/retiredPropertyUids, мапперы), либо подключить реального потребителя —
персистенцию истории выполнения квестов между запусками. Пока решение «держать»: не удалять
эти сущности при общих зачистках мёртвого кода, обоснование искать в KDoc CalculateQuests.

## Риски если не исправить

Новый читатель снова потратит раунд на распутывание «почему это мёртвое, но не удалено»;
при слепой зачистке мёртвого кода сущности удалят вместе с зафиксированным намерением их удержать.

## Блокер

Ждёт решения, зафиксированного в записи: td-036-dead-xp-quest-entities. Вернуться к долгу при появлении триггера из записи (для td-033/td-038 - решение поднять тест-инфраструктуру, разбирать одной задачей; td-034 - рецидив обрывов соседних запросов; td-036 - фича истории выполнения квестов).
