package com.dia.validation.sparql;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SparqlCircuitBreakerBranchTest {

    private static SparqlEndpointUnavailableException down() {
        return new SparqlEndpointUnavailableException("NKD", "down");
    }

    @Test
    void failedTrialAfterCooldown_reopensTheBreaker() throws InterruptedException {
        SparqlCircuitBreaker breaker = new SparqlCircuitBreaker("NKD", 1, 50);
        assertThatThrownBy(() -> breaker.call(() -> {
            throw down();
        })).isInstanceOf(SparqlEndpointUnavailableException.class);
        assertThat(breaker.isOpen()).isTrue();

        Thread.sleep(80);
        assertThat(breaker.isOpen()).as("cooldown expired: half-open").isFalse();

        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> breaker.call(() -> {
            calls.incrementAndGet();
            throw down();
        })).isInstanceOf(SparqlEndpointUnavailableException.class).hasMessage("down");
        assertThat(calls.get()).as("trial call went through").isEqualTo(1);
        assertThat(breaker.isOpen()).as("failed trial re-opens").isTrue();

        // next call fast-fails without invoking the action
        assertThatThrownBy(() -> breaker.call(() -> {
            calls.incrementAndGet();
            return "x";
        })).hasMessageContaining("circuit breaker open");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void successResetsConsecutiveFailures() {
        SparqlCircuitBreaker breaker = new SparqlCircuitBreaker("NKD", 2, 60_000);
        assertThatThrownBy(() -> breaker.call(() -> {
            throw down();
        })).isInstanceOf(SparqlEndpointUnavailableException.class);
        assertThat(breaker.call(() -> "ok")).isEqualTo("ok");
        assertThatThrownBy(() -> breaker.call(() -> {
            throw down();
        })).isInstanceOf(SparqlEndpointUnavailableException.class);

        assertThat(breaker.isOpen()).as("failures were not consecutive").isFalse();
    }
}
