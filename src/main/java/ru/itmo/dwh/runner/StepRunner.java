package ru.itmo.dwh.runner;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.exception.EtlFailure;
import ru.itmo.dwh.service.AnalyticsService;
import ru.itmo.dwh.service.BenchmarkService;
import ru.itmo.dwh.service.CheckService;
import ru.itmo.dwh.service.SchemaService;
import ru.itmo.dwh.service.StatsService;
import ru.itmo.dwh.service.etl.EtlService;
import ru.itmo.dwh.service.etl.FailPoint;
import ru.itmo.dwh.service.generator.DirtyService;
import ru.itmo.dwh.service.generator.GeneratorService;
import ru.itmo.dwh.service.generator.MutationService;

import java.util.List;

/**
 * Выполняет шаги из app.steps по порядку.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class StepRunner implements ApplicationRunner {
    
    private final AppProperties props;
    private final SchemaService schema;
    private final GeneratorService generator;
    private final MutationService mutation;
    private final DirtyService dirty;
    private final EtlService etl;
    private final CheckService check;
    private final StatsService stats;
    private final AnalyticsService analytics;
    private final BenchmarkService benchmark;

    @Override
    public void run(ApplicationArguments args) {
        List<Step> steps = props.steps();
        log.info("Сценарий ({} шагов): {}", steps.size(), steps);
        long total = System.currentTimeMillis();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            log.info("---------- [{}/{}] {} ----------", i + 1, steps.size(), step);
            long t0 = System.currentTimeMillis();
            try {
                execute(step);
            } catch (EtlFailure expected) {
                log.warn("Ожидаемый (имитированный) сбой: {}", expected.getMessage());
            }
            log.info("[{}/{}] {} завершён за {} с", i + 1, steps.size(), step, (System.currentTimeMillis() - t0) / 1000.0);
        }
        log.info("Сценарий выполнен за {} с", (System.currentTimeMillis() - total) / 1000.0);
    }

    private void execute(Step step) {
        switch (step) {
            case RESET -> schema.resetAll();
            case RESET_OLTP -> schema.resetOltp();
            case RESET_DWH -> schema.resetDwh();
            case SCHEMA -> schema.createAll();
            case PG_INDEXES -> schema.createPgIndexes();
            case PG_DROP_INDEXES -> schema.dropPgIndexes();
            case GENERATE_INIT -> generator.init();
            case GENERATE_INCREMENT -> generator.increment();
            case MUTATE -> mutation.mutate();
            case DIRTY -> dirty.dirty();
            case ETL -> etl.run(FailPoint.NONE);
            case ETL_FAIL_AFTER_EXTRACT -> etl.run(FailPoint.EXTRACT);
            case ETL_FAIL_AFTER_DIMS -> etl.run(FailPoint.DIMS);
            case ETL_FAIL_AFTER_FACTS -> etl.run(FailPoint.FACTS);
            case OPTIMIZE -> etl.optimize();
            case CHECK -> check.run();
            case STATS -> stats.print();
            case ANALYTICS -> analytics.run();
            case BENCHMARK -> benchmark.run();
        }
    }
}
