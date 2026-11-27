---
id: td-058
title: Публичный GitlabApi.execute(Request) и расширение executeFor(request) не имеют вызывающих
module: network
tags: [cleanup]
priority: "🟢"
found: 2026-11-27
task: "review-judge ревью коммита 8314952 (закрытие td-041/042/045/046/048/051/053, удаление td-037/td-047)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

У `GitlabApi.execute(request: Request)` и у топ-левел расширения
`GitlabApi.executeFor(request: GitlabApi.Request)` нет ни одного вызова во всём дереве.
Все боевые обращения идут через member-расширение `GitlabApi.Request.executeFor()` (и
напрямую `Request.execute()`), а этот публичный вход остаётся мёртвой точкой-дублем.

td-045, закрытый коммитом 8314952, предлагал два варианта: делегировать
(`execute(request) = request.execute()`) либо удалить оба мёртвых входа. Коммит выбрал
делегирование, поэтому мёртвая публичная точка осталась. Запись самого td-045 удалена
вместе с закрытием, так что обоснование «оставили осознанно» из репозитория пропало.

Комментарий над методом («shares the retry loop, the rate limiter and the
physical-attempt counter with every other caller») верен для единственной реализации
`RequestImpl`, но параметр типизирован публичным интерфейсом `Request`: для любой внешней
реализации гарантия ретраев/лимитера/счётчика не выполняется.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - `GitlabApi.execute(request: Request)` с комментарием над ним; вызовов нет (номера строк не указаны: сдвигаются правками)
- `src/main/kotlin/com/suenara/gitlabstats/network/GitlabApi.kt` - extension `GitlabApi.executeFor(request)`, использует тот же вход; вызовов нет

## Предлагаемое решение

- Удалить оба мёртвых входа, оставив единственный боевой путь `Request.execute()` /
  member-extension `Request.executeFor()`; либо
- если вход решено сохранить - сказать это прямо в комментарии (вызовов пока нет, вход
  зарезервирован) и не обещать гарантию для чужих реализаций `Request`.

## Риски если не исправить

Читатель верит комментарию, ищет вызывающих, не находит и сомневается, что путь боевой;
мёртвый публичный API продолжает требовать внимания при каждом рефакторинге GitlabApi.
Появившийся в будущем вызывающий через этот вход получит незаметную деградацию для
не-`RequestImpl` реализации.
