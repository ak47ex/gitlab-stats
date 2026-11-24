---
id: td-016
title: LLM-отчёты выпадают из навигации между отчётами - контракт держится на HTML-разметке
module: usecase
tags: [design]
priority: "🟡"
found: 2026-08-04
task: "ревью коммита 37d0a26 (навигация между отчётами)"
status: open
originSessionId: "c3c42ee1-9889-4fef-aac4-74e829766695"
---

## Проблема

`InjectReportNavigation` вставляет меню перехода между отчётами, находя в готовом HTML якорь
`<a href="index.html" class="back-link">...</a>`. Этот якорь генерируют только генераторы из
`usecase/` (`GenerateUserStatsHtml`, `GenerateReviewLeaderboardHtml`,
`GenerateGamificationReport`, `GenerateCrossTeamHtml`, `GenerateCommonPages`).

`generate_llm_report` тоже регистрирует отчёт в `ReportRegistry` (категория `LLM_REPORT`), но
HTML для него пишет `llm/LLMReportGenerator.kt`, который `ReportStyles`/`back-link` не
использует вовсе (grep по пакету `llm/` не находит `back-link`). В результате для LLM-отчётов
инъекция возвращает `null`, логируется `L.warn("No back-link anchor found...")`, файл остаётся
без изменений.

Итог - асимметрия: LLM-отчёт **появляется пунктом меню** на всех остальных страницах (он
есть в реестре), но сам меню не получает и вообще не имеет выхода на главную. Пользователь,
перешедший на LLM-отчёт, снова оказывается в тупике - ровно та проблема, которую коммит
закрывал для остальных страниц.

Глубже это протечка implementation detail: точка вставки завязана на конкретную HTML-строку
одного слоя генераторов, а не на контракт «я зарегистрирован в ReportRegistry». Любой новый
producer HTML, не использующий `usecase/html`, автоматически выпадает из фичи - без ошибки
сборки, только с WARN в логе.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/usecase/InjectReportNavigation.kt:93` - `Regex("""<a href="index\.html" class="back-link">.*?</a>""")`
- `src/main/kotlin/com/suenara/gitlabstats/llm/LLMReportGenerator.kt:222` - `<body>` без back-link
- `src/main/kotlin/com/suenara/gitlabstats/action/GenerateLLMReportAction.kt:146` - регистрация отчёта в реестре

## Предлагаемое решение

Минимум: добавить `BACK_LINK_CSS` + анкор `<a href="index.html" class="back-link">` в
`LLMReportGenerator` - LLM-отчёт получит и выход на главную, и меню, без изменения механизма.

Чище: заменить поиск back-link на обязательный маркер-комментарий
(`<!-- report-nav:anchor -->`), который проставляет каждый producer HTML как часть контракта
«я регистрируюсь в ReportRegistry». Отсутствие маркера тогда становится явным нарушением
контракта, а не тихим скипом.

Заодно задокументировать в CLAUDE.md (раздел «Система Site Builder»), что `build_site`
постобрабатывает файлы других actions, и какие требования это накладывает на генератор HTML.

## Риски если не исправить

LLM-отчёт остаётся тупиком (нет ни выхода на главную, ни меню), при этом снаружи выглядит
полноценным пунктом навигации. Каждый следующий генератор отчётов вне `usecase/html`
молча повторит ту же дырку.
