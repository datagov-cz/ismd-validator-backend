package com.dia.ofn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How {@link OfnSpecification} reads the pinned context URL and the concept variants from a schema. */
class OfnSpecificationBranchTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CONTEXT = """
            {"@context": {"iri": "@id", "typ": "@type"}}
            """;

    @Test
    void contextUrl_pinnedAsPlainConst() {
        OfnSpecification specification = specification("""
                {"properties": {"@context": {"const": "https://example.org/kontext.jsonld"}}}
                """);

        assertThat(specification.contextUrl()).isEqualTo("https://example.org/kontext.jsonld");
        assertThat(specification.conceptSchemasByType()).isEmpty();
    }

    @Test
    void contextUrl_pinnedAsTheConstOptionOfOneOf() {
        OfnSpecification specification = specification("""
                {"properties": {"@context": {"oneOf": [
                    {"type": "array", "contains": {"const": "https://example.org/v1.jsonld"}},
                    {"const": "https://example.org/v2.jsonld"}
                ]}}}
                """);

        assertThat(specification.contextUrl()).isEqualTo("https://example.org/v2.jsonld");
    }

    @Test
    void schemaThatDoesNotPinTheContext_isRejected() {
        assertThatThrownBy(() -> specification("""
                {"properties": {"@context": {"oneOf": [{"type": "string"}]}}}
                """))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("@context");
    }

    @Test
    void conceptVariants_areKeyedByTitle_andValidateConcepts() {
        OfnSpecification specification = specification("""
                {"properties": {
                    "@context": {"const": "https://example.org/kontext.jsonld"},
                    "pojmy": {"items": {"anyOf": [
                        {"title": "Třída", "required": ["iri"]},
                        {"title": "Vlastnost", "required": ["iri", "definiční-obor"]}
                    ]}}
                }}
                """);
        JsonNode concept = read("{\"iri\": \"https://example.org/a\"}");

        assertThat(specification.conceptSchemasByType()).containsOnlyKeys("Třída", "Vlastnost");
        assertThat(specification.conceptSchemasByType().get("Třída").validate(concept)).isEmpty();
        assertThat(specification.conceptSchemasByType().get("Vlastnost").validate(concept)).isNotEmpty();
        assertThat(specification.conceptSchema().validate(concept)).isEmpty();
        assertThat(specification.contextIndex().idAlias()).isEqualTo("iri");
    }

    @Test
    void bundled_isLoadedOnce() {
        assertThat(OfnSpecification.bundled()).isSameAs(OfnSpecification.bundled());
    }

    private static OfnSpecification specification(String schema) {
        return new OfnSpecification(read(CONTEXT), read(schema));
    }

    private static JsonNode read(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
