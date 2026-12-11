package com.dia.validation.support;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Skips the annotated test class or method unless every listed rule is enabled in
 * {@code validation.rules.enabled[...]}, so rules can be switched off in properties without touching tests.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(RuleEnabledCondition.class)
public @interface EnabledIfRulesEnabled {

    /** Rule keys, i.e. rule file names without {@code .ttl}. */
    String[] value();
}
