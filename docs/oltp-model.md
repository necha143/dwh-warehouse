# Модель OLTP-базы «Склад» (PostgreSQL, схема `wh`)

Нормализация: 3НФ. Скрипт: `src/main/resources/sql/oltp/01_schema.sql`.

- **Первичные ключи:** `id UUID`, значение задаёт приложение (как в остальных сервисах); внешние ключи `<сущность>_id UUID`. Ограничения именуются: `pk_`, `fk_`, `uq_`, `ck_`.
- **Время:** `created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()` и `updated_at TIMESTAMP WITH TIME ZONE` (пуст, пока строку не меняли). Триггер `wh.set_updated_at` ставит `updated_at` при любом `UPDATE`.
- **Изменения для ETL:** момент последнего изменения строки это `COALESCE(updated_at, created_at)`, по нему и по индексам `ix_*_changed` ETL ищет новое и изменённое (watermark).
- **Воспроизводимость:** генератор строит UUID из того же `seed`, что и остальные данные (`service.generator.Ids`), поэтому одинаковый `seed` даёт одинаковые идентификаторы.

![fLLDZziW4BtpApXkMqVTlLQhrPvwwQKzz8m8dgrHp4TXI1Kb_UybTcPn4YGIzHB7ysRUuyq0Veqe0oOpia7tm9KEQWGMDzfw6QJXexQ0Em_S1HmSOs1HuuuhYV3BXHtVCyu_SjtpBpob_7X-_lxjvIK7LwlyOwM1Z6nbK8CC3q-FZnzoniyVKuQEeeSH48x5Q-T6a9Rz9OMOl1yrX1iKEgvSiXXs7VU3ip1pIuLwcx4YKyZ_o023In4….png](uml/fLLDZziW4BtpApXkMqVTlLQhrPvwwQKzz8m8dgrHp4TXI1Kb_UybTcPn4YGIzHB7ysRUuyq0Veqe0oOpia7tm9KEQWGMDzfw6QJXexQ0Em_S1HmSOs1HuuuhYV3BXHtVCyu_SjtpBpob_7X-_lxjvIK7LwlyOwM1Z6nbK8CC3q-FZnzoniyVKuQEeeSH48x5Q-T6a9Rz9OMOl1yrX1iKEgvSiXXs7VU3ip1pIuLwcx4YKyZ_o023In4%E2%80%A6.png)

## Как устроены движения

Одна строка `stock_movement` = одно изменение остатка одного товара на одном складе. Для каждой операции известно: товар, количество, дата и время (`movement_ts`), тип (`movement_type_id`), источник или назначение (`supplier_id`, `counterparty_warehouse_id`) и документ-основание (`doc_type`, `doc_id`, `doc_line_id`). Перемещение между складами порождает две строки (`TRANSFER_OUT` и `TRANSFER_IN`).

| Тип | Код | Направление |
|---|---|---|
| 1 | RECEIPT: поступление от поставщика | +1 |
| 2 | SHIPMENT: отгрузка клиенту | -1 |
| 3 | TRANSFER_OUT: перемещение, списание с отправителя | -1 |
| 4 | TRANSFER_IN: перемещение, оприходование у получателя | +1 |

## Осознанные решения

- В `stock_movement` нет `NOT NULL` и `CHECK` на `quantity`, `unit_price`, `doc_*`. В реальных системах «грязные» данные приходят из интеграций и импортов; без этого контролю качества ETL нечего ловить.
- В документах (`receipt_item` и др.) ограничения строгие: `quantity > 0`, `unit_price >= 0`.
- Мягкое удаление (`is_deleted`): по `updated_at` нельзя обнаружить физически удалённую строку.
- `stock_balance` имеет собственный `id UUID`, а пара (склад, товар) защищена `UNIQUE`: у всех таблиц одинаковый тип ключа.
- `movement_type`: четыре строки с фиксированными UUID (`00000000-0000-4000-8000-00000000000N`), на них ссылается код (`entity.MovementTypes`).
- Служебные таблицы генератора: `generator_state` (ключ-значение: номера запусков, последняя дата, без UUID) и `generator_dirty` (журнал внедрённых некорректных записей). ETL их не читает.
