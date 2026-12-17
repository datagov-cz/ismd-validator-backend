package com.dia.validation.sparql;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SafeIriBranchTest {

    @ParameterizedTest
    @ValueSource(strings = {"HTTP://example.org/x", "HTTPS://example.org/x", "https://example.org/a?b=c#d"})
    void acceptsHttpSchemesCaseInsensitively(String iri) {
        assertThat(SafeIri.isSafeHttpIri(iri)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://x/a<b", "https://x/a>b", "https://x/a\"b", "https://x/a{b", "https://x/a}b",
            "https://x/a|b", "https://x/a^b", "https://x/a`b", "https://x/a\\b", "https://x/a\tb",
            "https://x/a\u0000b"})
    void rejectsEveryCharacterThatCouldBreakOutOfAnIriReference(String iri) {
        assertThat(SafeIri.isSafeHttpIri(iri)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"mailto:a@example.org", "urn:uuid:1234", "file:///etc/passwd", "#frag-only", "//host/x"})
    void rejectsNonHttpAndSchemelessReferences(String iri) {
        assertThat(SafeIri.isSafeHttpIri(iri)).isFalse();
    }
}
