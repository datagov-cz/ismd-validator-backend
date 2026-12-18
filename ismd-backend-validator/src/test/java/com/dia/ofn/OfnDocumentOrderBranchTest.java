package com.dia.ofn;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OfnDocumentOrderBranchTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final OfnDocumentOrder order = new OfnDocumentOrder(OfnSpecification.bundled().contextIndex());

    @Test
    void unknownKeys_goLast_inTheirOriginalOrder_andTermsFollowTheContext() {
        ObjectNode document = mapper.createObjectNode();
        document.put("neznámé-b", 1);
        document.putObject("název").put("cs", "x");
        document.put("neznámé-a", 2);
        document.put("typ", "Slovník");
        document.put("iri", "https://slovník.gov.cz/test");
        document.put("@context", "https://example.org/kontext.jsonld");
        ObjectNode concept = document.putArray("pojmy").addObject();
        concept.put("definice", "d");
        concept.put("neznámé", "n");
        concept.put("název", "n");
        concept.put("iri", "https://slovník.gov.cz/test/pojem/a");

        ObjectNode ordered = order.apply(document);

        assertThat(keys(ordered)).containsExactly("@context", "iri", "typ", "název", "pojmy", "neznámé-b", "neznámé-a");
        assertThat(keys((ObjectNode) ordered.get("pojmy").get(0))).containsExactly("iri", "název", "definice", "neznámé");
        assertThat(ordered).isEqualTo(document);
    }

    private static List<String> keys(ObjectNode node) {
        List<String> keys = new ArrayList<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }
}
