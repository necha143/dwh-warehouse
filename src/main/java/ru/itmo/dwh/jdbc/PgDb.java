package ru.itmo.dwh.jdbc;

import org.springframework.stereotype.Component;

import javax.sql.DataSource;

@Component
public class PgDb extends Db {
    public PgDb(DataSource dataSource) {
        super("PostgreSQL", dataSource);
    }
}
