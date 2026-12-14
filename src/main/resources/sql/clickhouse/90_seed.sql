-- Календарь 2000-01-01 .. 2040-12-31
INSERT INTO dwh.dim_date
SELECT d                                                                                                                     AS date,
       toYYYYMMDD(d)                                                                                                         AS date_key,
       toYear(d)                                                                                                             AS year,
       toQuarter(d)                                                                                                          AS quarter,
       toMonth(d)                                                                                                            AS month,
       ['Январь','Февраль','Март','Апрель','Май','Июнь','Июль','Август','Сентябрь','Октябрь','Ноябрь','Декабрь'][toMonth(d)] AS month_name,
       toISOWeek(d)                                                                                                          AS week,
       toDayOfMonth(d)                                                                                                       AS day_of_month,
       toDayOfWeek(d)                                                                                                        AS day_of_week,
       ['Понедельник','Вторник','Среда','Четверг','Пятница','Суббота','Воскресенье'][toDayOfWeek(d)]                         AS day_name,
       toDayOfWeek(d) >= 6                                                                                                   AS is_weekend
FROM (SELECT toDate('2000-01-01') + number AS d FROM numbers(14976));

-- Неизвестные члены измерений (ключ 0)
INSERT INTO dwh.dim_supplier (supplier_id, name, country, phone, is_active, is_deleted, batch_id, source_modified_at,
                              _version)
VALUES (toUUID('00000000-0000-0000-0000-000000000000'), 'Не определён', '', '', 0, 0, 0,
        toDateTime64('1970-01-01 00:00:01', 6), 0);

INSERT INTO dwh.dim_category (category_id, name, is_deleted, batch_id, source_modified_at, _version)
VALUES (toUUID('00000000-0000-0000-0000-000000000000'), 'Не определена', 0, 0, toDateTime64('1970-01-01 00:00:01', 6),
        0)
