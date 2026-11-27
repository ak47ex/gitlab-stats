---
id: td-066
title: Причина молчаливых зависаний CI не установлена; премис коммита ad6748f ложен
module: network
tags: [reliability]
priority: "🟠"
found: 2026-11-27
task: "review-judge ревью коммита ad6748f (sendAsync + Future.get под зависания CI)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Коммит ad6748f обосновывался тем, что `HttpClient.send()` игнорирует прерывание потока,
поэтому `withTimeout` + `runInterruptible` не могли оборвать зависшее тело ответа, и
CI-джоба висела до stuck-киллера (~100 минут; job 412717615, 13/30 отчётов, тишина
посреди батча деталей MR). Премис ложен для JDK, под который собран проект
(`jvmToolchain(17)`):

- `jdk.internal.net.http.HttpClientImpl.send` на JDK 17+ реализован как
  `sendAsync(...).get()`, а на `InterruptedException` сам делает `cf.cancel(true)` и
  пробрасывает исключение (см. исходник `HttpClientImpl.java`, метод `send`).
- Эмпирически: локальный сервер отдаёт заголовки и замирает на теле; поток, заблокированный
  в `client.send(...)`, выходит по `Thread.interrupt()` за единицы миллисекунд - так же, как
  `sendAsync(...).get(timeout)`.

Значит старая связка `withTimeout` + `runInterruptible` + `send()` уже ограничивала каждую
попытку 120 с, а новый внутренний `future.get(120s)` недостижим: внешний `withTimeout(120s)`
стартует раньше и при равных сроках всегда срабатывает первым. Реальная причина столь
долгой тишины остаётся неустановленной; коммит ad6748f её не закрывает (и по поведению на
активном пути ничего не меняет).

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - путь запроса
  (`execute(HttpRequest)`, `withTimeout` + `runInterruptible` в `RequestImpl.execute`)
- `src/main/kotlin/com/suenara/gitlabstats/network/RateLimiter.kt` - `semaphore.acquire()`
  без таймаута, а `withTimeout` стоит внутри пермита (отдельно этот механизм больше
  нигде не отслеживается)
- `src/main/kotlin/com/suenara/gitlabstats/Main.kt` - `startHangWatchdog`: снимает стеки
  всех потоков, когда есть обмены с GitLab в полёте и ни один не начался и не завершился
  за 10 минут; счётчики `inFlight` и `lastActivityAt` живут в `GitlabApi.kt`
  (`inFlightCount()`, `sinceLastActivityMillis()`)

## Предлагаемое решение

Причину устанавливать по факту, а не по гипотезе. Дамп больше не снимается вручную:
`startHangWatchdog` в `Main.kt` сам печатает стеки всех потоков, когда есть обмены с
GitLab в полёте и ни один не начался и не завершился за 10 минут (порог `stallMs`), не
чаще раза в 5 минут и не больше трёх раз за прогон. Осталось получить такой дамп на
реальном зависании CI и разобрать его. Кандидаты, которые гипотеза «send не
прерывается» не объясняет и потому этим коммитом не закрыты:

- голодание по пермитам `RateLimiter` (`semaphore.acquire()` без таймаута, `withTimeout`
  стоит внутри пермита);
- блокирующий `cf.cancel(true)`/`future.cancel(true)` на разделяемом HTTP/2-соединении -
  td-034;
- зависание вне HTTP-пути (парсинг, запись кэша и т.п.).

## Риски если не исправить

Молчаливые зависания CI продолжаются. Следующая попытка «починить» рискует снова опереться
на неверную гипотезу и не дать эффекта, потому что настоящий источник зависания неизвестен.
