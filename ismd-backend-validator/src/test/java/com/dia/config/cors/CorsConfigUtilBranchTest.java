package com.dia.config.cors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.cors.CorsConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigUtilBranchTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", ",", " , ,"})
    void parseOrigins_nullBlankOrOnlySeparators_isEmpty(String raw) {
        assertThat(CorsConfigUtil.parseOrigins(raw)).isEmpty();
    }

    @Test
    void parseOrigins_trimsAndDropsEmptySegments() {
        assertThat(CorsConfigUtil.parseOrigins(" https://a.gov.cz ,, https://b.gov.cz ,"))
                .containsExactly("https://a.gov.cz", "https://b.gov.cz");
    }

    @Test
    void production_withoutOrigins_rejectsEveryCrossOriginRequest() {
        CorsConfiguration config = new CorsConfigUtil("").createProductionCorsConfiguration();

        assertThat(config.getAllowedOrigins()).isEmpty();
        assertThat(config.getAllowedOriginPatterns()).isNull();
        assertThat(config.checkOrigin("https://validator.example.gov.cz")).isNull();
        assertThat(config.getMaxAge()).isEqualTo(3600L);
    }

    @Test
    void production_withOrigins_allowsOnlyThose() {
        CorsConfiguration config = new CorsConfigUtil("https://fe.gov.cz").createProductionCorsConfiguration();

        assertThat(config.checkOrigin("https://fe.gov.cz")).isEqualTo("https://fe.gov.cz");
        assertThat(config.checkOrigin("http://localhost:3000")).isNull();
        assertThat(config.getExposedHeaders()).contains("Content-Disposition", "X-Request-Id");
        assertThat(config.getAllowCredentials()).isTrue();
    }

    @Test
    void stage_allowsListedOriginsAndLocalhostOnly() {
        CorsConfiguration config = new CorsConfigUtil("https://stage.gov.cz").createStageCorsConfiguration();

        assertThat(config.checkOrigin("https://stage.gov.cz")).isEqualTo("https://stage.gov.cz");
        assertThat(config.checkOrigin("http://localhost:5173")).isEqualTo("http://localhost:5173");
        assertThat(config.checkOrigin("http://192.168.1.10")).isNull();
    }

    @Test
    void local_allowsDevelopmentPatterns_withShortMaxAge() {
        CorsConfiguration config = new CorsConfigUtil(null).createLocalCorsConfiguration();

        assertThat(config.checkOrigin("http://192.168.1.10")).isEqualTo("http://192.168.1.10");
        assertThat(config.checkOrigin("https://abc.ngrok-free.app")).isEqualTo("https://abc.ngrok-free.app");
        assertThat(config.checkOrigin("https://evil.example.com")).isNull();
        assertThat(config.getMaxAge()).isEqualTo(600L);
    }
}
