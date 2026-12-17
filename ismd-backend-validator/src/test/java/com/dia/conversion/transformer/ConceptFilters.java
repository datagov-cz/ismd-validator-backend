package com.dia.conversion.transformer;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Builds a {@link ConceptFilterUtil} the way Spring does ({@code @Value} injection, then {@code @PostConstruct}),
 * from the given {@code concept.filter.*} properties.
 */
final class ConceptFilters {

    /** The regex production ships in application.properties: elements marked "do not import". */
    static final String DO_NOT_IMPORT_REGEX = "https://slovník\\.gov\\.cz/neimportovat.*";
    static final String DO_NOT_IMPORT = "https://slovník.gov.cz/neimportovat/";

    private ConceptFilters() {
    }

    /** A filter that is enabled with the given regex. */
    static ConceptFilterUtil enabled(String regex) {
        return withProperties("concept.filter.enabled=true", "concept.filter.regex=" + regex);
    }

    static ConceptFilterUtil withProperties(String... properties) {
        AtomicReference<ConceptFilterUtil> bean = new AtomicReference<>();
        new ApplicationContextRunner()
                .withBean(ConceptFilterUtil.class)
                .withPropertyValues(Arrays.copyOf(properties, properties.length))
                .run(context -> bean.set(context.getBean(ConceptFilterUtil.class)));
        return bean.get();
    }
}
