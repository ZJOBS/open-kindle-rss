package com.openkindlerss.config;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author zhangjie
 */
@Configuration
@EnableConfigurationProperties({
    AppProperties.class,
    RateLimitProperties.class,
    FeedFetchProperties.class,
    CatalogProperties.class,
    PollingProperties.class,
    ContentFetchProperties.class,
    LibraryProperties.class,
    DeliveryProperties.class,
    DeliveryAutomationProperties.class,
    DeliverySafetyProperties.class,
    OperationsRecoveryProperties.class,
    OperationsCleanupProperties.class,
    OperationsBackupProperties.class,
    EpubProperties.class,
    OpenApiProperties.class
})
public class AppConfiguration {

    @Bean
    Clock systemClock() {
        return Clock.systemUTC();
    }
}
