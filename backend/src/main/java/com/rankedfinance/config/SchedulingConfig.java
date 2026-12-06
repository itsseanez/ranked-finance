package com.rankedfinance.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @EnableScheduling} switches on {@code @Scheduled} methods (timers). Off when {@code
 * app.sync.worker-enabled} is false, which is how tests keep the sync worker quiet.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "app.sync.worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
class SchedulingConfig {}
