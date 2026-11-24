---
id: td-039
title: RateLimiter не держит заявленный requestsPerSecond - параметр задаёт только конкурентность
module: network
tags: [design, performance]
priority: "🟡"
found: 2026-11-24
task: "review-judge ревью коммита 94b5722 (закрытие td-031/032/035): правка вынесла pacing-задержку из-под пермита, обсуждение вскрыло, что контракт rps не выполнялся и до неё"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Класс называется RateLimiter, KDoc и параметр `requestsPerSecond` обещают "Maximum number
of requests allowed per second", но семантика другая: семафор на N пермитов ограничивает
число одновременных in-flight запросов, а pacing-задержка (1000/N мс) тормозит только
собственный цикл каждого вызывающего. Агрегированная скорость при насыщенном семафоре
равна N/(rtt + delayMs) - при дефолтах (10 пермитов, rtt ~300 мс) это ~25 rps при
номинальных 10. Контракт не выполнялся ни до коммита 94b5722, ни после: коммит лишь
сдвинул фактический потолок (permits/(rtt+delay) -> permits/rtt); регрессия pacing
устраняется отдельным фиксом (возврат delay под пермит с release в finally), но остаточный
разрыв "имя обещает rps, код держит конкурентность" остаётся.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/RateLimiter.kt:13-15` - имя класса, параметр и KDoc обещают requests-per-second
- `src/main/kotlin/com/suenara/gitlabstats/network/RateLimiter.kt:22-35` - реализация semaphore+delay, реальный кап N/(rtt+delayMs)
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt:28` - единственный боевой потребитель, requestsPerSecond = 10

## Предлагаемое решение

Token bucket: общий под мьютексом "next allowed timestamp", `withLimit` перед выполнением
блока задерживается до своего слота - тогда requestsPerSecond получает заявленный смысл,
а пермит не протекает на suspend-точках (слот можно и нужно захватывать так, чтобы
отмена корутины не съедала его). Альтернатива дешевле: признать новую семантику формой -
переименовать в ConcurrencyLimiter/PacingLimiter и переписать KDoc как "ограничение
одновременных запросов + темп на вызывающего".

## Риски если не исправить

На инстансе GitLab с реальными rate-лимитами фактическая скорость в 2-2.5 раза выше
номинальной - больше 429, больше простоев по Retry-After (до 5 мин на ретрай), полезная
пропускная способность батча падает. Читатель RateLimiter ожидает защиту от 429, которой
нет.
