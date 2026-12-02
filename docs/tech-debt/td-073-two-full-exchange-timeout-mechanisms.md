---
id: td-073
title: Полный HTTP-обмен ограничивается двумя разными механизмами (GitlabApi и AvatarHtml)
module: usecase/html
tags: [duplication]
priority: "🟡"
found: 2026-12-03
task: "review коммита 713a9ad (AvatarHtml: sendAsync + future.get(10s) + cancel(true))"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Платформенное ограничение «HttpRequest.timeout() покрывает только фазу заголовков»
в проекте решено двумя независимыми механизмами:

- GitlabApi.kt - withTimeout + runInterruptible(Dispatchers.IO) вокруг client.send()
  (комментарий по-русски);
- AvatarHtml.kt (коммит 713a9ad) - sendAsync + future.get(10s) + future.cancel(true)
  (комментарий по-английски).

Одно и то же ограничение документировано в двух местах двумя способами; при
следующем изменении (другой таймаут, другой клиент, другой механизм отмены) править
надо оба места, и они разойдутся. Читатель, изучивший GitlabApi, будет удивлён другой
механикой в AvatarHtml. Глобальное kotlin-правило тоже предпочитает корутины
java.util.concurrent-стилю.

Смежное: td-007 - аватарки вообще ходят в сеть напрямую, минуя GitlabApi.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:218-227` - механизм withTimeout + runInterruptible
- `src/main/kotlin/com/suenara/gitlabstats/usecase/html/AvatarHtml.kt:49-59` - механизм sendAsync + future.get + cancel

## Предлагаемое решение

Вынести общий хелпер «обмен, ограниченный по времени» и использовать его в обоих
местах. Прямое переиспользование withTimeout упирается в то, что вызывающие
AvatarHtml - не-suspend HTML-билдеры: нужен либо suspend-каскад, либо runBlocking,
либо общий блокирующий хелпер. Это архитектурная развилка, а не механический фикс.

## Риски если не исправить

Дрейф: при смене таймаута/клиента/механизма отмены одно место поправят, второе
пропустят; рассуждения об отмене обменов в проекте останутся противоречивыми.
