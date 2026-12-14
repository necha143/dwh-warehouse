# ETL

Один запуск = класс `EtlService`, шаг `ETL` в `app.steps`. Extract делает Java, Transform / Data Quality / Load делает ClickHouse SQL-скриптами из `src/main/resources/sql/etl`: набор строк обрабатывается на порядки быстрее, чем построчно в Java.

![RLJBRjf05DtxAwwo0ecgD4iMKIA7jf4GVLZPLOfSS8aL1wWPcYqXZHAfQL4MNVOV8CKfXK9_uSuVzHnXXAbOpNZkUTmvS-NzZl5ZqpsFd3RMi1Qs_QQHiecy8FuKrWBnEnAOoAdxnd_lTm9vtUgOHXnuRoeijHlhoeuRXRMpbwqkzi3ieCvrEw1-SIfFvHoUnF5pEwvc8WAuEWuQaITxt4k9NPr4hKP9tXvNgqVL5mNHaIQsP-zjNov….png](uml/RLJBRjf05DtxAwwo0ecgD4iMKIA7jf4GVLZPLOfSS8aL1wWPcYqXZHAfQL4MNVOV8CKfXK9_uSuVzHnXXAbOpNZkUTmvS-NzZl5ZqpsFd3RMi1Qs_QQHiecy8FuKrWBnEnAOoAdxnd_lTm9vtUgOHXnuRoeijHlhoeuRXRMpbwqkzi3ieCvrEw1-SIfFvHoUnF5pEwvc8WAuEWuQaITxt4k9NPr4hKP9tXvNgqVL5mNHaIQsP-zjNov%E2%80%A6.png)

## Режимы

- **INITIAL:** водяного знака ещё нет, читается всё с 1970-01-01.
- **INCREMENTAL:** читаются строки, у которых момент изменения `COALESCE(updated_at, created_at)` лежит в окне `(watermark - overlap, upper]`. `upper` это время PostgreSQL на старте запуска минус `safety-lag`. Полное перечитывание таблиц не выполняется (кроме крошечного справочника типов движений).

## Контроль качества

Правила идут в порядке приоритета, строка получает первую сработавшую причину (`sql/etl/dq_movement.sql`).

| Код | Условие |
|---|---|
| `MISSING_REQUIRED` | нет количества, цены или документа-основания |
| `BAD_QUANTITY` | количество <= 0 |
| `BAD_PRICE` | цена < 0 |
| `BAD_DATE` | дата операции вне `min-movement-date` .. `max-movement-date` |
| `UNKNOWN_PRODUCT`, `UNKNOWN_WAREHOUSE`, `UNKNOWN_SUPPLIER`, `UNKNOWN_MOVEMENT_TYPE` | нарушение ссылочной логики |
| `IMPOSSIBLE_OP` | абсурдное количество, приход без поставщика, перемещение без склада-контрагента или на тот же склад |
| `DUPLICATE` | повтор движения по тому же документу, строке и типу, в батче или уже в факте |

Отклонённые строки не теряются: они лежат в `ctl.quarantine` с кодом, текстом причины и исходной строкой в JSON. Сходится равенство «строк в источнике = строк в DWH + строк в карантине» (проверка в `CheckService`).

## Идемпотентность и сбои

| Механизм | Что гарантирует |
|---|---|
| watermark двигается только в конце успешного запуска | при сбое повтор перечитает тот же диапазон |
| факт вставляется, только если пары `(movement_id, версия)` ещё нет | повторный запуск вставляет 0 строк; скорректированное движение вставляется новой версией |
| `ReplacingMergeTree` | если дубль всё же попал, схлопнется при слиянии |
| версия товара создаётся только при смене хэша атрибутов | повторный запуск не плодит версии |
| витрины пересчитываются срезами целиком | повторный пересчёт даёт те же числа |
| карантин: ключ сортировки `(entity, source_id, source_version, reason_code)` | одна и та же отклонённая версия записывается один раз |

Для проверки сбоя есть шаги `ETL_FAIL_AFTER_EXTRACT`, `ETL_FAIL_AFTER_DIMS`, `ETL_FAIL_AFTER_FACTS`: запуск падает после выбранной стадии, прогон сценария продолжается. После такого сбоя `CHECK` честно показывает расхождение (витрины отстали), а после повторного `ETL` все проверки проходят.

## Служебные таблицы

| Таблица | Содержимое |
|---|---|
| `ctl.etl_log` | `batch_id`, `started_at`, `finished_at`, `status`, `rows_read`, `rows_loaded`, `rows_rejected`, `error_message` |
| `ctl.etl_log_entity` | то же по сущностям + границы окна |
| `ctl.etl_watermark` | водяной знак по каждой сущности |
| `ctl.quarantine` | отклонённые записи |
