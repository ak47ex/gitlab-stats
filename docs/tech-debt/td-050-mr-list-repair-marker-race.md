---
id: td-050
title: Repair-путь недекодируемых MR-строк может не вернуть их, если параллельная дельта заново поставит снятый маркер
module: repository
tags: [reliability]
priority: "🟡"
found: 2026-11-27
task: "ревью fix-коммита f365fbf (C2 - cache-hit для windowed ALL-списков MR)"
status: open
originSessionId: "1a34803f-c99b-4414-9774-348aded55b98"
---

## Проблема

В ветке ремонта недекодируемых строк buildWindowedSnapshot снимает маркер снимка
(deleteListSnapshot), затем удаляет сами строки (deleteMrsFromCache) и уходит в полный
листинг (coldSnapshot). Порядок "сначала снять маркер, потом удалить строки" закрывает
случай последовательного сбоя. Но deleteListSnapshot и putListSnapshot - две независимые
безусловные записи, между ними нет никакой синхронизации, поэтому параллельный action на
том же проекте может отменить снятие маркера.

Последовательность (action A ремонтирует, action B - параллельный отчёт по тому же проекту):

1. A: getListSnapshotTime видит маркер M_old, getNonOpenedMrsFromCache находит
   недекодируемые строки, deleteListSnapshot снимает маркер, deleteMrsFromCache удаляет строки.
2. B: getListSnapshotTime успел прочитать M_old до шага 1, а getNonOpenedMrsFromCache
   читает кэш уже после шага 1 - недекодируемых строк больше нет, B идёт дельта-путём,
   успешно пишет дельту и ставит маркер putListSnapshot(B.deltaStartedAt).
3. A: coldSnapshot падает на remoteSource.getAll (сеть, 5xx - по контракту transport-сбои
   не ловятся, прогон падает громко).

Итог: удалённые строки в кэш не вернулись, но маркер снова живой. Следующий прогон верит
маркеру, дельта от deltaStartedAt минус час не вернёт MR со старым updatedAt, и эти MR
тихо исчезают из всех windowed-отчётов навсегда. Это остаточная (более узкая) форма того же
дефекта, который закрывал fix-коммит; воспроизводится только при одновременных action'ах на
одном проекте плюс сбой полного листинга, поэтому вероятность низкая, но окно реальное и
лежит в самом коммите.

Почему это возможно: ActionController.run исполняет все action'ы конкурентно
(concurrentMap), несколько action'ов штатно бьют по одному projectId, у каждого свой
экземпляр MergeRequestRepository без общей синхронизации маркера, а ObjectBox-хранилище
общее.

## Где

- src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRepository.kt:167-186 - repair-путь: deleteListSnapshot -> deleteMrsFromCache -> coldSnapshot
- src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestRepository.kt:217-223 - дельта-путь безусловно пишет маркер через putListSnapshot
- src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt:141-143 - deleteListSnapshot (свой callInTx)
- src/main/kotlin/com/suenara/gitlabstats/repository/mergerequest/MergeRequestLocalSource.kt:161-165 - putListSnapshot (безусловная перезапись, без compare-and-set)
- src/main/kotlin/com/suenara/gitlabstats/action/ActionController.kt:35-73 - action'ы исполняются конкурентно (concurrentMap)

## Предлагаемое решение

1. Предпочтительно: сделать запись маркера условной (compare-and-set). putListSnapshot
   принимает ожидаемое предыдущее значение (для дельты - прочитанный markerTime, для
   холодного листинга - прочитанное null или будущее значение) и внутри одной write-tx
   пишет, только если текущий маркер всё ещё равен ожидаемому. Тогда B не сможет
   воскресить маркер, снятый repair-путём, а штатная гонка двух дельт (оба читали M_old)
   останется безвредной: маркер сдвинет первая, вторая просто пропустит запись.
2. Либо не полагаться на отсутствие строки как на состояние "untrusted": при ремонте
   писать явный untrusted-признак вместо удаления и проверять его перед дельта-путём.

## Риски если не исправить

При редком стечении (недекодируемые строки + параллельный отчёт по тому же проекту +
сбой полного листинга) MR навсегда пропадают из windowed-списков и из отчётов: маркер
живой, дельта их не вернёт, следующий полный листинг не запустится. Молча, без warn и
ошибки.
