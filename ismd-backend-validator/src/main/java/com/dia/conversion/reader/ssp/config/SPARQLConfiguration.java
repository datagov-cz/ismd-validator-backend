package com.dia.conversion.reader.ssp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Binds {@code conversion.ssp.*}: the SSP SPARQL endpoint that {@code /api/converter/ssp/convert} reads a vocabulary
 * from. Resilience follows the tool's external endpoints: a timeout on every query and a circuit breaker, no retry.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "conversion.ssp")
public class SPARQLConfiguration {

    private String sparqlEndpoint = "https://xn--slovnk-7va.gov.cz/sparql";

    /** Timeout of one SSP query, milliseconds. */
    private int timeoutMs = 60000;

    private CircuitBreaker circuitBreaker = new CircuitBreaker();

    @Data
    public static class CircuitBreaker {
        /** Consecutive SSP failures before the breaker opens. */
        private int failureThreshold = 5;
        /** How long the breaker stays open before a trial call, milliseconds. */
        private long cooldownMs = 30000;
    }
}
