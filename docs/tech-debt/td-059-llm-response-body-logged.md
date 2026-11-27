---
id: td-059
title: LLM-клиенты логируют тело ответа провайдера целиком
module: llm
tags: [security]
priority: "🟡"
found: 2026-11-27
task: "review-judge ревью коммита 8314952 (td-042 «не логировать тело ответа» применён только к GitLab-пути)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

Коммит 8314952 закрыл td-042 тем, что GitLab-путь (`util/ApiUtils.kt`, `wrapApiError`)
больше не пишет тело ответа в лог - только код, Content-Type и длину. Но тот же класс
проблемы в LLM-клиентах остался: при не-200 они логируют полный `response.body()`
провайдера и вставляют его в текст `LLMException`.

Тело ответа LLM-провайдера при ошибке может содержать эхо промпта - то есть фрагменты
данных MR (заголовки, описания, имена), которые шли в модель. Это оседает в долгоживущем
CI-логе. Формулировка «Never log the body» в новом комментарии и «response bodies are not
logged» в сообщении коммита описывают политику шире, чем фактическое покрытие (только
GitLab), поэтому расхождение ещё и вводит в заблуждение.

Формально вне scope td-042 (тот чинил конкретную строку GitLab-пути), поэтому запись, а
не правка в этом же коммите.

## Где

- `src/main/kotlin/com/suenara/gitlabstats/llm/OpenAICompatibleClient.kt:48` - `L.error("LLM API error: ... - ${response.body()}")`
- `src/main/kotlin/com/suenara/gitlabstats/llm/OpenAICompatibleClient.kt:49` - тело в тексте `LLMException`
- `src/main/kotlin/com/suenara/gitlabstats/llm/OllamaClient.kt:58` - `L.error("Ollama API error: ... - ${response.body()}")`

## Предлагаемое решение

Применить тот же приём, что в `wrapApiError`: логировать код статуса, Content-Type и
длину тела, без самого тела (и без тела в тексте исключения); либо явно сузить
формулировку политики в комментарии до «GitLab API responses».

## Риски если не исправить

При ошибке LLM-провайдера фрагмент промпта с корпоративными данными MR попадает в CI-лог,
доступный шире, чем замаскированные переменные, и хранящийся дольше токена.
