package com.dia.validation.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An unreachable NKD delays one conversion by up to threshold x timeout, because the lookups run sequentially until the
 * breaker opens. With 5 x 10 s, conversions took 59.7 s against the 60 s gateway timeout (2026-12-21 and 2026-12-28).
 */
class GlobalValidationOutageBudgetTest {

    private static final long MAX_OUTAGE_DELAY_MS = 20_000;

    @Test
    void shippedProperties_keepOutageDelayWithinBudget() throws IOException {
        var properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        GlobalValidationConfiguration config = new Binder(new MapConfigurationPropertySource(properties))
                .bind("validation.global", GlobalValidationConfiguration.class).get();

        assertThat(outageDelayMs(config)).isPositive().isLessThanOrEqualTo(MAX_OUTAGE_DELAY_MS);
    }

    @Test
    void codeDefaults_keepOutageDelayWithinBudget() {
        assertThat(outageDelayMs(new GlobalValidationConfiguration())).isPositive().isLessThanOrEqualTo(MAX_OUTAGE_DELAY_MS);
    }

    private static long outageDelayMs(GlobalValidationConfiguration config) {
        return (long) config.getCircuitBreaker().getFailureThreshold() * config.getSparql().getTimeout();
    }
}
