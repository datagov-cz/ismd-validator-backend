package com.dia.validation.config;

import com.dia.exception.ValidationConfigurationException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuleManagerBranchTest {

    @Test
    void brokenRuleFile_withoutContinueOnRuleError_failsWhileLoadingThatFile() {
        ValidationConfiguration config = new ValidationConfiguration();
        config.setRulesDirectory("classpath:validation/rules-broken/");
        config.setContinueOnRuleError(false);
        config.setRuleEnabled("local-ok", true);
        RuleManager rm = new RuleManager(config, new DefaultResourceLoader());

        assertThatThrownBy(rm::loadRules)
                .isInstanceOf(ValidationConfigurationException.class)
                .hasMessage("Failed to load rule: local-broken.ttl")
                .hasCauseInstanceOf(Exception.class);
    }
}
