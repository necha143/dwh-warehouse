# Архитектура проекта

Учебный прототип аналитической системы для склада: генератор данных → PostgreSQL (OLTP) → ETL → ClickHouse (DWH) → витрины → аналитика. Весь код на Java 21 / Spring Boot, запускается из IDE, сценарий задаётся в `application.properties` (`app.steps`).

## Общая схема
![LLFDRjD04BxlKunwQaK3TmweJOgAeY82uPOYD3YBOyLUBxlhXWWXfUN0WGFY4JXpYGefa91KwXFilX4pTd7CnJlV_CytumFhqBWYIuKT9qgZmGoYFDEvaihrtJILO6JaKCMf549ZDCPOmauNpx3bhyFC__8hl_5NVk7N92zWjwzDec9evxdRsu5t0c3GTr8_AvIIvWMW1LEAR3YM9A3BJL-QioIIf-fnuT0bkQeLHubnqrjKHiTISUX….png](uml/LLFDRjD04BxlKunwQaK3TmweJOgAeY82uPOYD3YBOyLUBxlhXWWXfUN0WGFY4JXpYGefa91KwXFilX4pTd7CnJlV_CytumFhqBWYIuKT9qgZmGoYFDEvaihrtJILO6JaKCMf549ZDCPOmauNpx3bhyFC__8hl_5NVk7N92zWjwzDec9evxdRsu5t0c3GTr8_AvIIvWMW1LEAR3YM9A3BJL-QioIIf-fnuT0bkQeLHubnqrjKHiTISUX%E2%80%A6.png)

## Слои кода (`src/main/java/ru/itmo/dwh`)

| Пакет | Отвечает за |
|---|---|
| `WarehouseApplication` | точка входа (UTC как часовой пояс JVM) |
| `config` | `AppProperties`: все настройки `app.*` одним типизированным объектом; `PropertiesConfig`: его секции как отдельные бины, сервисы получают только свою часть |
| `runner` | `Step` (список шагов) и `StepRunner`: выполняет `app.steps` по порядку |
| `entity` | JPA-сущности таблиц OLTP (`wh.*`) с ключом `id UUID`, служебные `created_at` / `updated_at` в `Audited`, константы типов движений `MovementTypes` |
| `repository` | Spring Data репозитории и JPQL / native-запросы к OLTP; `BulkInserter` вставляет пачки сущностей с заранее заданным UUID (`persist` без лишнего SELECT) |
| `jdbc` | сырой JDBC: `PgDb` (пул PostgreSQL), `ChDb` (пул ClickHouse), общая база `Db` |
| `mapper` | `StagingRowMapper`: строка PostgreSQL → строка staging ClickHouse |
| `exception` | `DbException`, `EtlFailure` (имитированный сбой) |
| `util` | `Sql` (загрузка и подстановка SQL-ресурсов), `ResultPrinter` (таблица в лог) |
| `service` | бизнес-логика, по одному классу на задачу (см. ниже) |
| `service.generator` | генератор: симуляция склада, изменения, «грязные» данные |
| `service.etl` | ETL: оркестратор, журнал, описания сущностей источника |

### Сервисы

| Класс | Что делает |
|---|---|
| `SchemaService` | создаёт и пересоздаёт схему PostgreSQL и базы ClickHouse, индексы для бенчмарка |
| `GeneratorService` | первичная история и инкрементальные порции (шаги `GENERATE_INIT`, `GENERATE_INCREMENT`) |
| `MutationService` | изменение существующих данных (шаг `MUTATE`) |
| `DirtyService` | внедрение некорректных записей (шаг `DIRTY`) |
| `EtlService` | один запуск ETL: Extract → Transform / Data Quality → Load → витрины → фиксация |
| `CheckService` | сверки источник / DWH / витрины, проверка дублей (шаг `CHECK`) |
| `StatsService` | количество строк во всех таблицах (шаг `STATS`) |
| `AnalyticsService` | выполняет `sql/analytics/queries.sql` (шаг `ANALYTICS`) |
| `BenchmarkService` | сравнение PostgreSQL и ClickHouse (шаг `BENCHMARK`) |

## Где JPA, а где JDBC

- **JPA:** справочники, остатки, служебное состояние генератора, шаги `MUTATE` и `DIRTY`, PostgreSQL-часть сверок.
- **JDBC:** DDL-скрипты, потоковое чтение для ETL, пакетная запись документов и движений (`PgWriter`), бенчмарк, весь ClickHouse (у него нет JPA-диалекта, а трансформация идёт SQL-скриптами внутри БД).

## Ресурсы (`src/main/resources`)

| Путь | Содержимое |
|---|---|
| `application.properties` | все настройки и готовые сценарии запуска |
| `sql/oltp` | DDL OLTP, триггеры `updated_at`, аналитические индексы |
| `sql/clickhouse` | DDL баз `ctl`, `stg`, `dwh`, `mart`, календарь и неизвестные члены измерений |
| `sql/etl` | SQL-шаги ETL: измерения, контроль качества, факты, карантин, витрины |
| `sql/analytics` | 17 аналитических запросов |
| `sql/benchmark` | сопоставимые запросы для PostgreSQL и ClickHouse |

## Инфраструктура (`docker`)

| Путь | Содержимое |
|---|---|
| `docker-compose.yml` | PostgreSQL, ClickHouse, postgres-exporter, Prometheus, Grafana одной командой |
| `docker/clickhouse/config.d` | включение встроенного Prometheus-эндпоинта ClickHouse |
| `docker/prometheus` | цели сбора метрик |
| `docker/grafana` | источник данных и три дашборда (подключаются автоматически) |
