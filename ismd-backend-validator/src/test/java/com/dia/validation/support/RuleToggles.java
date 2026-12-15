package com.dia.validation.support;

import com.dia.utility.UtilityMethods;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Reads the {@code validation.rules.enabled[...]} toggles the way the test Spring context sees them
 * ({@code application.properties} overlaid by {@code application-test.properties}) without starting Spring,
 * so plain unit tests of a rule file can follow the same switch as the running validator.
 * Unlisted rules are enabled, matching {@code ValidationConfiguration.isRuleEnabled}.
 */
public final class RuleToggles {

    private static final String PREFIX = "validation.rules.enabled[";
    private static final Map<String, Boolean> TOGGLES = load();

    private RuleToggles() {
    }

    /** @param ruleName the rule's key, i.e. its file name without {@code .ttl} (e.g. {@code local-zdroj-pojmu}) */
    public static boolean isEnabled(String ruleName) {
        return TOGGLES.getOrDefault(normalize(ruleName), true);
    }

    private static Map<String, Boolean> load() {
        Map<String, Boolean> toggles = new HashMap<>();
        for (String file : new String[]{"application.properties", "application-test.properties"}) {
            Properties props = new Properties();
            try (InputStream is = RuleToggles.class.getClassLoader().getResourceAsStream(file)) {
                if (is == null) {
                    continue;
                }
                props.load(is);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + file, e);
            }
            props.stringPropertyNames().stream()
                    .filter(key -> key.startsWith(PREFIX) && key.endsWith("]"))
                    .forEach(key -> toggles.put(
                            normalize(key.substring(PREFIX.length(), key.length() - 1)),
                            Boolean.parseBoolean(props.getProperty(key).trim())));
        }
        return toggles;
    }

    private static String normalize(String ruleName) {
        return UtilityMethods.sanitizeForIRI(ruleName.toLowerCase());
    }
}
