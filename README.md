# Склад: генератор → PostgreSQL → ETL → ClickHouse → витрины

## Структура проекта

```
dwh-warehouse
├── docker-compose.yml            весь стенд: PostgreSQL, ClickHouse, мониторинг
├── docker/                       конфиги ClickHouse, Prometheus, Grafana (дашборды)
├── docs/                         архитектура, модели OLTP и DWH, ETL, сценарии (PlantUML)
├── pom.xml
└── src/main
    ├── java/ru/itmo/dwh
    │   ├── WarehouseApplication      точка входа
    │   ├── config/                   AppProperties (настройки app.*), PropertiesConfig
    │   ├── runner/                   Step, StepRunner: выполняет app.steps
    │   ├── entity/                   JPA-сущности OLTP
    │   ├── repository/               Spring Data репозитории
    │   ├── jdbc/                     PgDb, ChDb: сырой JDBC и пулы соединений
    │   ├── mapper/                   StagingRowMapper: PostgreSQL → staging
    │   ├── exception/                DbException, EtlFailure
    │   ├── util/                     Sql, ResultPrinter
    │   └── service/
    │       ├── SchemaService         создание и пересоздание схем
    │       ├── CheckService          сверки и проверки дублей
    │       ├── StatsService          счётчики строк
    │       ├── AnalyticsService      аналитические запросы
    │       ├── BenchmarkService      PostgreSQL против ClickHouse
    │       ├── generator/            генератор: первичная история, порции, изменения, «грязные» данные
    │       └── etl/                  ETL: Extract, качество, загрузка, витрины
    └── resources
        ├── application.properties    все настройки и готовые сценарии
        └── sql/                      oltp, clickhouse, etl, analytics, benchmark
```