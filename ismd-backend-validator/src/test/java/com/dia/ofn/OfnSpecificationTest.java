package com.dia.ofn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OfnSpecificationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * In draft 2020-12 "format" is only an annotation unless format assertions are switched on.
     * The OFN schema relies on "format": "iri", so a bad IRI must be reported.
     */
    @Test
    void schema_assertsFormats() throws Exception {
        JsonNode context = mapper.readTree("{\"@context\": {}}");
        JsonNode schema = mapper.readTree("""
                {
                  "$schema": "https://json-schema.org/draft/2020-12/schema",
                  "type": "object",
                  "properties": {
                    "@context": {"const": "https://example.org/context.jsonld"},
                    "iri": {"type": "string", "format": "iri"},
                    "pojmy": {"type": "array", "items": {"anyOf": []}}
                  }
                }
                """);
        OfnSpecification specification = new OfnSpecification(context, schema);

        assertThat(specification.schema().validate(mapper.readTree("{\"iri\": \"not an iri\"}"))).isNotEmpty();
        assertThat(specification.schema().validate(mapper.readTree("{\"iri\": \"https://example.org/a\"}"))).isEmpty();
    }
}
