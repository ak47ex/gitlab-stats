---
id: td-046
title: getApprovesCount трактует не-200 ответ как 0 одобрений - рейтинг ревьюеров молча обнуляется
module: repository
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "review-judge ревью коммита d69b4e3 (откат лимитера 30->10 и IOException при исчерпании ретраев)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

`getApprovesCount` читает только заголовок `x-total` и не проверяет код ответа:

```kotlin
return api.get("...?approved_by_ids[]=$userId&state=...&per_page=1")
    .execute().paginationTotalOrNull ?: 0L
```

Ветка `else -> return result` в `GitlabApi` осознанно отдаёт вызывающему постоянные 4xx
(кроме 429) и неожиданные 3xx. У такого ответа (401/403 нет scope на approvals, 404
проект/MR недоступен, 301/302) нет заголовка `x-total`, поэтому `paginationTotalOrNull`
даёт `null`, и функция возвращает `0L` без единой строки лога. Дальше `GetReviewersInfo`
строит по этим числам рейтинг ревьюеров - все позиции молча обнуляются, отчёт выглядит
полным. Это тот же класс молчаливой неполноты, что чинил коммит d69b4e3, но на
постоянных 4xx (для 429/5xx после d69b4e3 бросается IOException, и он доходит до
ActionController, потому что `concurrentMap` исключения не глотает).

Проблема существовала до d69b4e3 и не усугублена им.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRemoteSource.kt:46-53` - чтение `paginationTotalOrNull ?: 0L` без проверки `code`
- `src/main/kotlin/com/suenara/gitlabstats/util/ApiUtils.kt` - `paginationTotalOrNull` = только заголовок `x-total`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/GetReviewersInfo.kt:57`, `:78` - рейтинг по этим числам
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt`, `RequestImpl.execute()` - ветка `else -> return result`

## Предлагаемое решение

- После `execute()` проверять `code`: `200 -> paginationTotalOrNull ?: 0L`, иначе бросать
  (или как минимум `L.error` с кодом и URI) вместо возврата 0.
- Отдельно (сокращение запросов): сейчас это N+1 - отдельный HTTP-запрос `per_page=1` на
  каждую пару (проект, пользователь); счётчик одобрений лучше брать из уже загруженного
  списка MR/approvals.

## Риски если не исправить

На инстансе, где у токена нет scope на approvals (или проект/MR недоступен), рейтинг
ревьюеров молча обнуляется, ошибки в логе нет, отчёт выглядит достоверным.
