---
id: td-008
title: Общий тултип-скрипт вставляет data-tooltip через innerHTML - escapeHtml там не защищает
module: usecase/html
tags: [security]
priority: "🟡"
found: 2026-08-04
task: "ревью коммита 85dd775 - вынос общего HTML-слоя из генераторов отчётов"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

`ReportScripts.TOOLTIP_HANDLER_JS` рендерит содержимое тултипа через `innerHTML`:

```js
tooltip.innerHTML = target.dataset.tooltip.replace(/\\n/g, '<br>');
```

`innerHTML` тут нужен ради подстановки `<br>` вместо `\n`. Побочный эффект: для данных,
попадающих в `data-tooltip`, обычного `HtmlEscaping.escapeHtml` **недостаточно**. Браузер
раскодирует HTML-entities в момент чтения атрибута через `dataset`, поэтому экранированный
`&lt;img&gt;` вернётся из `dataset.tooltip` как `<img>` и будет повторно проинтерпретирован уже
как разметка при присваивании в `innerHTML`. Классический DOM-based XSS через двойную
интерпретацию: разработчик добавляет `escapeHtml(userName)` в тултип, видит корректный HTML в
исходнике страницы и считает, что защитился, - а защиты нет.

Прямо сейчас эксплуатации нет: проверены все места формирования `data-tooltip` в
`GenerateUserStatsHtml.kt` и `GenerateReviewLeaderboardHtml.kt` - там только статические
описания метрик и числа, пользовательских имён/username в тултипах нет. Это ловушка на будущее,
и ближайшие же работы из очереди (сортировка, поиск - пункт 2.3 плана warm-yawning-kazoo.md)
естественно захотят положить в тултип имя разработчика.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/html/ReportScripts.kt:27` - присваивание в `innerHTML`
- `src/main/kotlin/com/suenara/gitlabstats/usecase/html/HtmlEscaping.kt:13-19` - `escapeHtml`, чей KDoc обещает безопасность "для атрибутов", что для этого конкретного атрибута неверно
- Потребители: `usecase/GenerateUserStatsHtml.kt:610-655`, `usecase/GenerateReviewLeaderboardHtml.kt:577-613` (сегодня только статика)

## Предлагаемое решение

Убрать `innerHTML` из общего скрипта - собирать содержимое текстовыми узлами:

```js
target.dataset.tooltip.split('\n').forEach((line, i) => {
    if (i) tooltip.appendChild(document.createElement('br'));
    tooltip.appendChild(document.createTextNode(line));
});
```

Тогда `escapeHtml` в атрибуте становится достаточным условием, и ловушка исчезает вместо того,
чтобы жить в комментарии. Альтернатива-минимум - предупреждение в KDoc `ReportScripts` и
`HtmlEscaping.escapeHtml` о том, что для `data-tooltip` нужен double-encode.

## Риски если не исправить

Первая же UX-доработка, которая положит имя пользователя в тултип, получит XSS, причём с виду
корректно экранированный код будет выглядеть безопасным на ревью.
