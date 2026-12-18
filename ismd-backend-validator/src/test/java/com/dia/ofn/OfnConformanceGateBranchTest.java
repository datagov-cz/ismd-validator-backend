package com.dia.ofn;

import com.dia.ofn.ConformanceIssue.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Value shapes and cascade cases of {@link OfnConformanceGate} not covered by {@link OfnConformanceGateTest}.
 */
class OfnConformanceGateBranchTest {

    private static final String NS = "https://slovník.gov.cz/test/pojem/";

    private final ObjectMapper mapper = new ObjectMapper();
    private final OfnConformanceGate gate = new OfnConformanceGate(OfnSpecification.bundled());

    // ---------------------------------------------------------------- types

    @Test
    void nonTextType_andTypeNamingAPropertyTerm_areDropped() {
        ObjectNode a = třída("a");
        ((ArrayNode) a.get("typ")).add(42).add("název");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(texts(concept(result, "a").get("typ"))).containsExactly("Pojem", "Koncept", "Třída");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).extracting(ConformanceIssue::message)
                .containsExactly("typ 42 není definován v kontextu OFN",
                        "typ \"název\" není definován v kontextu OFN");
        assertThat(result.issuesOfKind(Kind.CONCEPT_EXCLUDED)).isEmpty();
    }

    @Test
    void singleTypeString_staysAString() {
        ObjectNode document = vocabulary(třída("a"));
        document.put("typ", "Slovník");

        GateResult result = gate.apply(document);

        assertThat(result.document().get("typ").isTextual()).isTrue();
        assertThat(result.document().get("typ").asText()).isEqualTo("Slovník");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).isEmpty();
    }

    @Test
    void conceptWithoutAnyKnownType_isCheckedAgainstTheGenericSchema_andExcluded() {
        ObjectNode a = třída("a");
        a.put("typ", "Neexistující");

        GateResult result = gate.apply(vocabulary(a, třída("b")));

        assertThat(iris(result)).containsExactly(NS + "b");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.location()).isEqualTo("pojmy[a]/typ"));
        assertThat(result.issuesOfKind(Kind.CONCEPT_EXCLUDED)).singleElement()
                .satisfies(issue -> assertThat(issue.conceptIri()).isEqualTo(NS + "a"));
    }

    // ---------------------------------------------------------------- value shapes

    @Test
    void singleValueTerm_withSeveralValues_isDropped() {
        ObjectNode a = třída("a");
        a.putArray("agenda").add("https://example.org/a1").add("https://example.org/a2");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(concept(result, "a").has("agenda")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.message()).isEqualTo("pole povoluje jedinou hodnotu, nalezeno 2"));
    }

    @Test
    void objectInTermWithoutNestedContext_isDropped() {
        ObjectNode a = třída("a");
        ArrayNode equivalents = a.putArray("ekvivalentní-pojem");
        equivalents.addObject().put("iri", "https://example.org/x");
        equivalents.add("https://example.org/y");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(texts(concept(result, "a").get("ekvivalentní-pojem"))).containsExactly("https://example.org/y");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> {
                    assertThat(issue.message()).startsWith("pole nepovoluje vnořený objekt");
                    assertThat(issue.location()).isEqualTo("pojmy[a]/ekvivalentní-pojem[x]");
                });
    }

    @Test
    void nonTextIri_isDropped() {
        ObjectNode a = třída("a");
        a.put("agenda", 5);

        GateResult result = gate.apply(vocabulary(a));

        assertThat(concept(result, "a").has("agenda")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.message()).isEqualTo("hodnota není IRI: 5"));
    }

    @Test
    void timeInstant_typeScopedTermsAreChecked() {
        ObjectNode document = vocabulary(třída("a"));
        ObjectNode created = document.putObject("vytvořeno");
        created.put("typ", "Časový okamžik");
        created.put("datum", "2026-01-10");
        created.put("datum_a_čas", 5);
        created.put("je_nespecifikovaný", "ano");
        created.put("neznámé", "x");
        ObjectNode updated = document.putObject("aktualizováno");
        updated.put("typ", "Časový okamžik");
        updated.put("datum", " ");

        GateResult result = gate.apply(document);

        JsonNode instant = result.document().get("vytvořeno");
        assertThat(instant.get("typ").asText()).isEqualTo("Časový okamžik");
        assertThat(instant.get("datum").asText()).isEqualTo("2026-01-10");
        assertThat(instant.has("datum_a_čas")).isFalse();
        assertThat(instant.has("je_nespecifikovaný")).isFalse();
        assertThat(instant.has("neznámé")).isFalse();
        assertThat(result.document().get("aktualizováno").has("datum")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).extracting(ConformanceIssue::location)
                .containsExactlyInAnyOrder("vytvořeno/datum_a_čas", "vytvořeno/je_nespecifikovaný",
                        "vytvořeno/neznámé", "aktualizováno/datum");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).extracting(ConformanceIssue::message)
                .contains("hodnota není text (xsd:dateTimeStamp): 5",
                        "hodnota není logická hodnota (true/false): \"ano\"");
    }

    @Test
    void nestedObject_withNothingLeft_isRemoved() {
        ObjectNode document = vocabulary(třída("a"));
        document.putObject("vytvořeno").put("neznámé", "x");

        GateResult result = gate.apply(document);

        assertThat(result.document().has("vytvořeno")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.location()).isEqualTo("vytvořeno/neznámé"));
    }

    @Test
    void literalWhereAnObjectIsExpected_isDropped() {
        ObjectNode a = třída("a");
        a.putArray("definující-nelegislativní-zdroj").add("Směrnice EU");
        ObjectNode document = vocabulary(a);
        ((ArrayNode) document.get("pojmy")).add("není pojem");

        GateResult result = gate.apply(document);

        assertThat(iris(result)).containsExactly(NS + "a");
        assertThat(concept(result, "a").has("definující-nelegislativní-zdroj")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).extracting(ConformanceIssue::message)
                .containsExactly("pole očekává objekt: \"Směrnice EU\"", "pole očekává objekt: \"není pojem\"");
    }

    @Test
    void languageTermWithPlainText_isDropped() {
        ObjectNode a = třída("a");
        a.put("popis", "bez jazyka");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(iris(result)).containsExactly(NS + "a");
        assertThat(concept(result, "a").has("popis")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.message()).startsWith("očekáván text s jazykem"));
    }

    @Test
    void typeTermUsedAsKey_isDropped_soItCannotOpenItsTypeScopedContext() {
        // "Koncept": {"název": ...} would otherwise resolve název from the outer scopes and emit
        // <a> skos:Concept [ skos:prefLabel ... ] - a triple OFN does not define.
        ObjectNode a = třída("a");
        a.putObject("Koncept").putObject("název").put("cs", "vložený");
        a.put("Třída", "text");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(iris(result)).containsExactly(NS + "a");
        assertThat(concept(result, "a").has("Koncept")).isFalse();
        assertThat(concept(result, "a").has("Třída")).isFalse();
        assertThat(concept(result, "a").get("název").get("cs").asText()).isEqualTo("a");
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED))
                .extracting(ConformanceIssue::location, ConformanceIssue::message)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("pojmy[a]/Koncept", "pole není definováno v kontextu OFN"),
                        org.assertj.core.groups.Tuple.tuple("pojmy[a]/Třída", "pole není definováno v kontextu OFN"));
    }

    @Test
    void nullValues_areRemovedWithoutIssue() {
        ObjectNode a = třída("a");
        a.putNull("agenda");
        a.putNull("ekvivalentní-pojem");

        GateResult result = gate.apply(vocabulary(a));

        assertThat(concept(result, "a").has("agenda")).isFalse();
        assertThat(concept(result, "a").has("ekvivalentní-pojem")).isFalse();
        assertThat(result.issues()).isEmpty();
    }

    // ---------------------------------------------------------------- cascade

    @Test
    void excludedConceptWithoutIri_isReportedByIndex_andOthersStay() {
        ObjectNode noIri = třída("x");
        noIri.remove("iri");

        GateResult result = gate.apply(vocabulary(noIri, třída("b")));

        assertThat(iris(result)).containsExactly(NS + "b");
        assertThat(result.issuesOfKind(Kind.CONCEPT_EXCLUDED)).singleElement()
                .satisfies(issue -> {
                    assertThat(issue.conceptIri()).isNull();
                    assertThat(issue.location()).isEqualTo("pojmy[0]");
                });
        assertThat(result.issuesOfKind(Kind.REFERENCE_REMOVED)).isEmpty();
    }

    @Test
    void cascade_removesOnlyReferenceTerms_andKeepsOtherValues() {
        ObjectNode b = třída("b");
        b.remove("název");                                   // b fails the schema
        ObjectNode c = třída("c");
        c.putArray("nadřazená-třída").add(NS + "b").add("https://example.org/jiná");
        ObjectNode document = c.putArray("definující-nelegislativní-zdroj").addObject();
        document.put("typ", "Digitální objekt");
        document.put("url", NS + "b");                       // xsd:anyURI, not a concept reference
        c.putObject("alternativní-název").putArray("cs").add(NS + "b");

        GateResult result = gate.apply(vocabulary(b, c));

        JsonNode kept = concept(result, "c");
        assertThat(texts(kept.get("nadřazená-třída"))).containsExactly("https://example.org/jiná");
        assertThat(kept.at("/definující-nelegislativní-zdroj/0/url").asText()).isEqualTo(NS + "b");
        assertThat(kept.at("/alternativní-název/cs/0").asText()).isEqualTo(NS + "b");
        assertThat(result.issuesOfKind(Kind.REFERENCE_REMOVED)).singleElement()
                .satisfies(issue -> assertThat(issue.location()).isEqualTo("pojmy[c]/nadřazená-třída"));
    }

    /**
     * A context whose concept list opens no nested context (its concept types are defined at the root):
     * concepts are read with the root terms only, and the cascade still works with them.
     */
    @Test
    void contextWithoutConceptScope_prunesWithRootTerms_andCascades() {
        OfnConformanceGate flatGate = new OfnConformanceGate(specificationWithoutConceptContext());
        ObjectNode b = třída("b");
        b.remove("název");                                   // b fails the schema
        ObjectNode c = třída("c");
        c.put("vytvořeno", NS + "b");                        // a root @id term referring to b
        c.put("definiční-obor", NS + "b");                   // not a root term

        GateResult result = flatGate.apply(vocabulary(b, c));

        assertThat(iris(result)).containsExactly(NS + "c");
        JsonNode kept = concept(result, "c");
        assertThat(kept.has("definiční-obor")).isFalse();
        assertThat(kept.has("vytvořeno")).isFalse();
        assertThat(result.issuesOfKind(Kind.VALUE_DROPPED)).singleElement()
                .satisfies(issue -> assertThat(issue.location()).isEqualTo("pojmy[c]/definiční-obor"));
        assertThat(result.issuesOfKind(Kind.REFERENCE_REMOVED)).singleElement()
                .satisfies(issue -> assertThat(issue.location()).isEqualTo("pojmy[c]/vytvořeno"));
    }

    // ---------------------------------------------------------------- builders

    private OfnSpecification specificationWithoutConceptContext() {
        OfnSpecification bundled = OfnSpecification.bundled();
        ObjectNode contextDocument = bundled.contextDocument().deepCopy();
        ObjectNode context = (ObjectNode) contextDocument.get("@context");
        JsonNode conceptContext = ((ObjectNode) context.get("pojmy")).remove("@context");
        for (String type : List.of("Pojem", "Koncept", "Třída")) {
            context.set(type, conceptContext.get(type));
        }
        return new OfnSpecification(contextDocument, bundled.schemaDocument());
    }

    private ObjectNode vocabulary(ObjectNode... concepts) {
        ObjectNode document = mapper.createObjectNode();
        document.put("@context", OfnSpecification.bundled().contextUrl());
        document.put("iri", "https://slovník.gov.cz/test");
        document.putArray("typ").add("Slovník").add("Tezaurus").add("Konceptuální model");
        document.putObject("název").put("cs", "Testovací slovník");
        ArrayNode pojmy = document.putArray("pojmy");
        for (ObjectNode concept : concepts) {
            pojmy.add(concept);
        }
        return document;
    }

    private ObjectNode třída(String name) {
        ObjectNode concept = mapper.createObjectNode();
        concept.put("iri", NS + name);
        concept.putArray("typ").add("Pojem").add("Koncept").add("Třída");
        concept.putObject("název").put("cs", name);
        return concept;
    }

    private static List<String> iris(GateResult result) {
        return StreamSupport.stream(result.document().get("pojmy").spliterator(), false)
                .map(concept -> concept.get("iri").asText())
                .toList();
    }

    private static JsonNode concept(GateResult result, String name) {
        return StreamSupport.stream(result.document().get("pojmy").spliterator(), false)
                .filter(concept -> concept.get("iri").asText().equals(NS + name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no concept " + name));
    }

    private static List<String> texts(JsonNode node) {
        List<String> values = new ArrayList<>();
        node.forEach(item -> values.add(item.asText()));
        return values;
    }
}
