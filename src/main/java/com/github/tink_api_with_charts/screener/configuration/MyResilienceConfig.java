package com.github.tink_api_with_charts.screener.configuration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.resilience.ResilienceConfiguration;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

@Configuration
public class MyResilienceConfig {

    @Autowired
    ConnectorConfiguration config;

    @Bean
    public ResilienceConfiguration resilienceConfiguration() {
        ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();
        return ResilienceConfiguration.builder(scheduledExecutor, config).build();
    }

}
