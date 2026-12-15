package com.dia.validation.support;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

import java.util.Arrays;
import java.util.List;

class RuleEnabledCondition implements ExecutionCondition {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        return context.getElement()
                .flatMap(element -> AnnotationSupport.findAnnotation(element, EnabledIfRulesEnabled.class))
                .map(annotation -> {
                    List<String> disabled = Arrays.stream(annotation.value())
                            .filter(rule -> !RuleToggles.isEnabled(rule))
                            .toList();
                    return disabled.isEmpty()
                            ? ConditionEvaluationResult.enabled("Rules enabled")
                            : ConditionEvaluationResult.disabled("Rules disabled in properties: " + disabled);
                })
                .orElse(ConditionEvaluationResult.enabled("No rule condition"));
    }
}
