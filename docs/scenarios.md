# Сценарии испытаний

Каждый сценарий это значение `app.steps` в `application.properties`. Запуск: класс `WarehouseApplication`.

| № | Сценарий | `app.steps` | Что должно быть видно |
|---|---|---|---|
| 1 | Первичная генерация и Initial Load | `RESET,GENERATE_INIT,ETL,CHECK` | режим `INITIAL`, все проверки `[OK]` |
| 2 | Повторный ETL без изменений | `ETL,CHECK` | `прочитано=0, загружено=0`, данные не изменились |
| 3 | Новая порция и Incremental Load | `GENERATE_INCREMENT,ETL,CHECK` | режим `INCREMENTAL`, читаются только новые строки |
| 4 | Изменение существующих данных | `MUTATE,ETL,CHECK` | новые версии товаров (SCD2), исправленные факты заменили старые |
| 5 | Некорректные данные | `DIRTY,ETL,CHECK` | таблица причин отклонения в логе, строки в `ctl.quarantine` |
| 6 | Частичный сбой и повтор | `GENERATE_INCREMENT,ETL_FAIL_AFTER_FACTS,CHECK,ETL,CHECK` | после сбоя `CHECK` показывает `[FAIL]` (витрины отстали), после повтора всё `[OK]` |
| 7 | Отсутствие дублей | входит в `CHECK` | дублей `movement_id` и бизнес-ключа нет |
| 8 | Сверка агрегатов | входит в `CHECK` | источник = DWH + карантин, суммы по складам, витрины = факт, остатки витрины = `stock_balance` |

## Полная демонстрация

```
RESET,GENERATE_INIT,ETL,CHECK,ETL,GENERATE_INCREMENT,ETL,MUTATE,ETL,DIRTY,ETL,GENERATE_INCREMENT,ETL_FAIL_AFTER_FACTS,ETL,CHECK,ANALYTICS
```

## Аналитика и производительность

- `ANALYTICS`: 17 запросов (`sql/analytics/queries.sql`), из них оконные: 3, 6, 7, 11, 12, 13.
- `PG_DROP_INDEXES,BENCHMARK,PG_INDEXES,BENCHMARK`: сравнение PostgreSQL (без индексов и с ними) и ClickHouse на четырёх задачах. Объём поднимается параметром `app.generator.target-movements`.

## Что смотреть в Grafana во время сценария

http://localhost:3000, папка **DWH**. Генерация нагружает PostgreSQL (запись строк, транзакции), ETL читает PostgreSQL и пишет в ClickHouse (вставка строк, число кусков, слияния), аналитика и бенчмарк нагружают чтение ClickHouse.
