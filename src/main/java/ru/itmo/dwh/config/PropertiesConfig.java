package ru.itmo.dwh.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PropertiesConfig {

    @Bean
    public AppProperties.Generator generatorProperties(AppProperties props) {
        return props.generator();
    }

    @Bean
    public AppProperties.Etl etlProperties(AppProperties props) {
        return props.etl();
    }

    @Bean
    public AppProperties.Analytics analyticsProperties(AppProperties props) {
        return props.analytics();
    }

    @Bean
    public AppProperties.Benchmark benchmarkProperties(AppProperties props) {
        return props.benchmark();
    }
}
