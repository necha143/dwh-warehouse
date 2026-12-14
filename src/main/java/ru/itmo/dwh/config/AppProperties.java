package ru.itmo.dwh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import ru.itmo.dwh.runner.Step;

import java.time.LocalDate;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @DefaultValue("SCHEMA") List<Step> steps,
        @DefaultValue Ch ch,
        @DefaultValue Generator generator,
        @DefaultValue Etl etl,
        @DefaultValue Analytics analytics,
        @DefaultValue Benchmark benchmark) {

    public record Ch(
            @DefaultValue("jdbc:clickhouse://localhost:18123/default?compress=false") String url,
            @DefaultValue("default") String username,
            @DefaultValue("changeme") String password,
            @DefaultValue("4") int poolSize) {
    }

    public record Generator(
            @DefaultValue("42") long seed,
            @DefaultValue("2024-01-01") LocalDate startDate,
            @DefaultValue("2025-12-31") LocalDate endDate,
            @DefaultValue("600000") int targetMovements,
            @DefaultValue("20") int categories,
            @DefaultValue("40") int suppliers,
            @DefaultValue("5") int warehouses,
            @DefaultValue("3000") int products,
            @DefaultValue("0.05") double deadProductShare,
            @DefaultValue("7") int incrementDays,
            @DefaultValue("2500") int incrementMovementsPerDay,
            @DefaultValue("20") int incrementNewProducts,
            @DefaultValue("1") int incrementNewSuppliers,
            @DefaultValue("5") double mutatePercent,
            @DefaultValue("50") int dirtyCount,
            @DefaultValue("5000") int batchSize) {
    }

    public record Etl(
            @DefaultValue("20000") int fetchSize,
            @DefaultValue("20000") int insertBatchSize,
            @DefaultValue("0") int overlapSeconds,
            @DefaultValue("0") int safetyLagSeconds,
            @DefaultValue("2000-01-01") LocalDate minMovementDate,
            @DefaultValue("2035-12-31") LocalDate maxMovementDate,
            @DefaultValue("1000000") long maxQuantity,
            @DefaultValue("7") int deficitDays) {
    }

    public record Analytics(@DefaultValue("15") int maxRows) {
    }

    public record Benchmark(
            @DefaultValue("1") int warmupRuns,
            @DefaultValue("5") int runs) {
    }
}
