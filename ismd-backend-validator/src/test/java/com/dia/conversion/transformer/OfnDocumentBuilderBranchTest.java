package com.dia.conversion.transformer;

import com.dia.conversion.data.*;
import com.dia.ofn.ConformanceIssue;
import com.dia.ofn.ConformanceIssue.Kind;
import com.dia.ofn.OfnSpecification;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.StreamSupport;

import static com.dia.conversion.transformer.ConceptFilters.DO_NOT_IMPORT;
import static com.dia.conversion.transformer.ConceptFilters.DO_NOT_IMPORT_REGEX;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Edge cases of {@link OfnDocumentBuilder} not covered by {@link OfnDocumentBuilderTest}: concept filtering,
 * hierarchy resolution, range detection, codelists and malformed reference values.
 */
class OfnDocumentBuilderBranchTest {

    private static final String NS = "https://slovník.gov.cz/";
    private static final String VOCABULARY = NS + "test";
    private static final String P = VOCABULARY + "/pojem/";
    private static final String OTHER = "https://slovník.gov.cz/jiný/pojem/";
    private static final String XSD = "http://www.w3.org/2001/XMLSchema#";
    private static final String LITERAL = "http://www.w3.org/2000/01/rdf-schema#Literal";

    private OfnDocumentBuilder builder = new OfnDocumentBuilder(new ConceptFilterUtil(), OfnSpecification.bundled());

    private final List<ClassData> classes = new ArrayList<>();
    private final List<PropertyData> properties = new ArrayList<>();
    private final List<RelationshipData> relationships = new ArrayList<>();
    private final List<HierarchyData> hierarchies = new ArrayList<>();
    private final VocabularyMetadata metadata = new VocabularyMetadata();

    // ---------------------------------------------------------------- vocabulary

    @Test
    void vocabularyWithoutDatesOrDescription_hasNoInstantsAndNoPopis() {
        metadata.setDescription("   ");

        JsonNode document = build().document();

        assertThat(document.has("vytvořeno")).isFalse();
        assertThat(document.has("aktualizováno")).isFalse();
        assertThat(document.has("popis")).isFalse();
    }

    @Test
    void blankClassName_isExcluded() {
        ClassData blank = new ClassData();
        blank.setId("EAID_2");
        blank.setName("   ");
        classes.add(blank);

        OfnDocumentBuilder.Result result = build();

        assertThat(iris(result)).isEmpty();
        assertThat(result.issues()).singleElement()
                .satisfies(issue -> assertThat(issue.kind()).isEqualTo(Kind.CONCEPT_EXCLUDED));
    }

    // ---------------------------------------------------------------- filtering

    @Test
    void filteredConcepts_andEverythingReferringToThem_areLeftOut() {
        builder = new OfnDocumentBuilder(ConceptFilters.enabled(DO_NOT_IMPORT_REGEX), OfnSpecification.bundled());
        cls("Řidič");
        cls("Skrytá").setIdentifier(DO_NOT_IMPORT + "pojem/skrytá");
        PropertyData hiddenProperty = prop("skrytá vlastnost", "Řidič", null);
        hiddenProperty.setIdentifier(DO_NOT_IMPORT + "pojem/skrytá-vlastnost");
        prop("vlastnost skryté", "Skrytá", null);
        rel("skrytý vztah", "Řidič", "Řidič").setIdentifier(DO_NOT_IMPORT + "pojem/skrytý-vztah");
        rel("ze skryté", "Skrytá", "Řidič");
        rel("do skryté", "Řidič", "Skrytá");
        hierarchy("Řidič", "Skrytá");
        hierarchy("Skrytá", "Řidič");

        OfnDocumentBuilder.Result result = build();

        assertThat(iris(result)).containsExactly(P + "řidič");
        assertThat(concept(result, "řidič").has("nadřazená-třída")).isFalse();
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void filteredReferenceValues_areOmittedWithoutIssues() {
        builder = new OfnDocumentBuilder(ConceptFilters.enabled(DO_NOT_IMPORT_REGEX), OfnSpecification.bundled());
        ClassData a = cls("A");
        a.setBroaderConcepts(List.of(DO_NOT_IMPORT + "pojem/obecný", OTHER + "obecný"));
        a.setEquivalentConcept(DO_NOT_IMPORT + "pojem/stejný;" + OTHER + "stejný");
        cls("B");
        prop("vlastnost", "A", null).setSuperProperty(DO_NOT_IMPORT + "pojem/nadvlastnost");
        rel("vztah", "A", "B").setSuperRelation(DO_NOT_IMPORT + "pojem/nadvztah");

        OfnDocumentBuilder.Result result = build();

        JsonNode concept = concept(result, "a");
        assertThat(texts(concept.get("nadřazený-pojem"))).containsExactly(OTHER + "obecný");
        assertThat(texts(concept.get("ekvivalentní-pojem"))).containsExactly(OTHER + "stejný");
        assertThat(concept(result, "vlastnost").has("nadřazená-vlastnost")).isFalse();
        assertThat(concept(result, "vztah").has("nadřazený-vztah")).isFalse();
        assertThat(result.issues()).isEmpty();
    }

    // ---------------------------------------------------------------- relationships

    @Test
    void relationshipWithoutDomainAndRange_hasNeither() {
        rel("vztah", null, null);
        rel("prázdný vztah", "  ", " ");

        OfnDocumentBuilder.Result result = build();

        for (String name : List.of("vztah", "prázdný-vztah")) {
            JsonNode concept = concept(result, name);
            assertThat(concept.has("definiční-obor")).as(name).isFalse();
            assertThat(concept.has("obor-hodnot")).as(name).isFalse();
        }
    }

    @Test
    void externalRelationship_isOnlyReported() {
        rel("cizí vztah", null, null).setIdentifier(OTHER + "cizí-vztah");

        OfnDocumentBuilder.Result result = build();

        assertThat(iris(result)).isEmpty();
        assertThat(only(result, Kind.EXTERNAL_CONCEPT).conceptIri()).isEqualTo(OTHER + "cizí-vztah");
    }

    @Test
    void superRelationAndSuperProperty_byIriOrName() {
        cls("A");
        rel("vztah", "A", "A").setSuperRelation(OTHER + "nadvztah/");
        prop("vlastnost", "A", null).setSuperProperty(" nad vlastnost ");

        OfnDocumentBuilder.Result result = build();

        assertThat(texts(concept(result, "vztah").get("nadřazený-vztah"))).containsExactly(OTHER + "nadvztah");
        assertThat(texts(concept(result, "vlastnost").get("nadřazená-vlastnost"))).containsExactly(P + "nad-vlastnost");
    }

    @Test
    void domainByUnknownName_isGeneratedInThisVocabulary_domainByIri_isKept() {
        prop("vlastnost", "Neznámá třída", null);
        prop("jiná vlastnost", OTHER + "třída/", null);

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "vlastnost").get("definiční-obor").asText()).isEqualTo(P + "neznámá-třída");
        assertThat(concept(result, "jiná-vlastnost").get("definiční-obor").asText()).isEqualTo(OTHER + "třída");
    }

    // ---------------------------------------------------------------- hierarchies

    @Test
    void hierarchy_ofRelationships_usesNadrazenyVztah() {
        cls("A");
        rel("pod", "A", "A");
        rel("nad", "A", "A");
        hierarchy("pod", "nad");

        assertThat(texts(concept(build(), "pod").get("nadřazený-vztah"))).containsExactly(P + "nad");
    }

    @Test
    void hierarchy_unknownSuperClass_fallsBackToItsIri() {
        cls("Pod");
        HierarchyData data = hierarchy("Pod", "Cizí");
        data.setSuperClassIRI(OTHER + "cizí/");

        assertThat(texts(concept(build(), "pod").get("nadřazená-třída"))).containsExactly(OTHER + "cizí");
    }

    @Test
    void hierarchy_withMissingSide_orExternalSubClass_orInvalidData_isSkipped() {
        cls("A");
        cls("Cizí").setIdentifier(OTHER + "cizí");
        hierarchy("A", "Neznámá");
        hierarchy("Neznámá", "A");
        hierarchy("Cizí", "A");
        hierarchy(" ", "A");

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "a").has("nadřazená-třída")).isFalse();
        assertThat(iris(result)).containsExactly(P + "a");
        assertThat(result.issues()).extracting(ConformanceIssue::kind).containsExactly(Kind.EXTERNAL_CONCEPT);
    }

    // ---------------------------------------------------------------- collisions

    @Test
    void iriCollision_ofDifferentNames_isNotASameNameConcept() {
        cls("A").setIdentifier(P + "x");
        cls("B").setIdentifier(P + "x");

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "x").at("/název/cs").asText()).isEqualTo("A");
        assertThat(only(result, Kind.CONCEPT_EXCLUDED).message()).contains("třída 'B'");
        assertThat(result.sameNameConcepts()).isEmpty();
    }

    @Test
    void iriCollision_ofSameNames_isASameNameConcept() {
        cls("Řidič");
        cls("řidič ").setIdentifier(P + "řidič");

        assertThat(build().sameNameConcepts())
                .containsExactly(new OfnDocumentBuilder.SameNameConcept(P + "řidič", "řidič "));
    }

    // ---------------------------------------------------------------- reference values

    @Test
    void broaderConcepts_nullListOrBlankItems_areIgnored() {
        cls("A").setBroaderConcepts(null);
        cls("B").setBroaderConcepts(Arrays.asList(null, "  ", OTHER + "obecný"));

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "a").has("nadřazený-pojem")).isFalse();
        assertThat(texts(concept(result, "b").get("nadřazený-pojem"))).containsExactly(OTHER + "obecný");
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void equivalentConcepts_skipBlankItems_reportInvalidOnes() {
        cls("A").setEquivalentConcept(OTHER + "x/; ;není iri;" + OTHER + "x");

        OfnDocumentBuilder.Result result = build();

        assertThat(texts(concept(result, "a").get("ekvivalentní-pojem"))).containsExactly(OTHER + "x");
        assertThat(only(result, Kind.VALUE_DROPPED).location()).isEqualTo("pojmy[a]/ekvivalentní-pojem");
    }

    @Test
    void sources_blankItemsAreSkipped_eliThatIsNoUrl_isReported() {
        cls("A").setRelatedSource("Zákon;;  ;https://www.e-sbirka.cz/eli/cz/sb/2000/361 par 2");

        OfnDocumentBuilder.Result result = build();

        JsonNode documents = concept(result, "a").get("související-nelegislativní-zdroj");
        assertThat(documents).hasSize(1);
        assertThat(documents.get(0).at("/název/cs").asText()).isEqualTo("Zákon");
        assertThat(concept(result, "a").has("související-ustanovení-právního-předpisu")).isFalse();
        assertThat(only(result, Kind.VALUE_DROPPED).location())
                .isEqualTo("pojmy[a]/související-ustanovení-právního-předpisu");
    }

    @Test
    void invalidAisCode_isReported() {
        cls("A").setAgendaSystemCode("AIS-1");

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "a").has("agendový-informační-systém")).isFalse();
        assertThat(only(result, Kind.VALUE_DROPPED).message()).contains("AIS-1");
    }

    @Test
    void publicity_unknownValue_andNonPublicWithoutProvision_areReported() {
        cls("A").setIsPublic("možná");
        cls("B").setIsPublic("Ne");

        OfnDocumentBuilder.Result result = build();

        assertThat(texts(concept(result, "a").get("typ"))).doesNotContain("Veřejný údaj", "Neveřejný údaj");
        assertThat(texts(concept(result, "b").get("typ"))).doesNotContain("Veřejný údaj", "Neveřejný údaj");
        assertThat(result.issues()).extracting(ConformanceIssue::message).containsExactly(
                "neznámá hodnota veřejnosti údaje 'možná'",
                "neveřejný údaj bez ustanovení dokládajícího neveřejnost");
    }

    @Test
    void classType_objectOfLaw() {
        cls("A").setType("Objekt práva");
        cls("B").setType("Něco jiného");

        OfnDocumentBuilder.Result result = build();

        assertThat(texts(concept(result, "a").get("typ"))).containsExactly("Pojem", "Koncept", "Třída", "Typ objektu práva");
        assertThat(texts(concept(result, "b").get("typ"))).containsExactly("Pojem", "Koncept", "Třída");
    }

    // ---------------------------------------------------------------- codelists

    @Test
    void codelistWithNkodDataset_isExported() {
        ClassData a = cls("A");
        a.setCodelistIri(" https://data.gov.cz/zdroj/číselník/x ");
        a.setCodelistNkodDataset("https://data.gov.cz/zdroj/datové-sady/1");

        JsonNode codelist = concept(build(), "a").get("instance-definovány-číselníkem");

        assertThat(codelist.get("iri").asText()).isEqualTo("https://data.gov.cz/zdroj/číselník/x");
        assertThat(codelist.get("typ").asText()).isEqualTo("Číselník");
        assertThat(codelist.get("datová-sada-v-nkod").asText()).isEqualTo("https://data.gov.cz/zdroj/datové-sady/1");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "https://data.gov.cz/x | ftp://data.gov.cz/sada | datová sada v NKOD 'ftp://data.gov.cz/sada' není http(s) IRI",
            "https://data.gov.cz/x | https://data.gov.cz/a b | datová sada v NKOD 'https://data.gov.cz/a b' není http(s) IRI",
            "http://data.gov.cz/a b | https://data.gov.cz/sada | číselník 'http://data.gov.cz/a b' není http(s) IRI",
            "urn:x | https://data.gov.cz/sada | číselník 'urn:x' není http(s) IRI",
            " | https://data.gov.cz/sada | datová sada v NKOD 'https://data.gov.cz/sada' nemá číselník",
    })
    void invalidCodelist_isReported(String codelist, String dataset, String message) {
        ClassData a = cls("A");
        a.setCodelistIri(codelist);
        a.setCodelistNkodDataset(dataset);

        OfnDocumentBuilder.Result result = build();

        assertThat(concept(result, "a").has("instance-definovány-číselníkem")).isFalse();
        assertThat(only(result, Kind.VALUE_DROPPED).message()).isEqualTo(message);
    }

    // ---------------------------------------------------------------- ranges

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "http://www.w3.org/2001/XMLSchema#string | xsd:string",
            "http://www.w3.org/2001/XMLSchema#neexistuje | " + LITERAL,
            "rdfs:Literal | " + LITERAL,
            "https://example.org/typ/ | https://example.org/typ",
            "ano | xsd:boolean",
            "42 | xsd:integer",
            "4.2 | xsd:double",
            "1.2.2024 | xsd:date",
            "10:30 | xsd:time",
            "2024-01-01T10:00:00 | xsd:dateTimeStamp",
            "2024-01-01T10:00:00Z | xsd:dateTimeStamp",
            "datum a čas | xsd:dateTimeStamp",
            "něco | " + LITERAL,
    })
    void propertyRange_isMappedOrDetected(String dataType, String expected) {
        prop("vlastnost", null, dataType);

        assertThat(concept(build(), "vlastnost").get("obor-hodnot").asText()).isEqualTo(expected);
    }

    // ---------------------------------------------------------------- input builders

    private ClassData cls(String name) {
        ClassData data = new ClassData();
        data.setName(name);
        classes.add(data);
        return data;
    }

    private PropertyData prop(String name, String domain, String dataType) {
        PropertyData data = new PropertyData();
        data.setName(name);
        data.setDomain(domain);
        data.setDataType(dataType);
        properties.add(data);
        return data;
    }

    private RelationshipData rel(String name, String domain, String range) {
        RelationshipData data = new RelationshipData();
        data.setName(name);
        data.setDomain(domain);
        data.setRange(range);
        relationships.add(data);
        return data;
    }

    private HierarchyData hierarchy(String sub, String sup) {
        HierarchyData data = new HierarchyData();
        data.setSubClass(sub);
        data.setSuperClass(sup);
        hierarchies.add(data);
        return data;
    }

    private OfnDocumentBuilder.Result build() {
        metadata.setName("test");
        OntologyData data = OntologyData.builder()
                .vocabularyMetadata(metadata)
                .classes(classes)
                .properties(properties)
                .relationships(relationships)
                .hierarchies(hierarchies)
                .build();
        return builder.build(data, NS);
    }

    // ---------------------------------------------------------------- result helpers

    private static JsonNode concept(OfnDocumentBuilder.Result result, String localName) {
        return StreamSupport.stream(result.document().get("pojmy").spliterator(), false)
                .filter(concept -> concept.get("iri").asText().equals(P + localName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no concept " + localName + " in " + iris(result)));
    }

    private static List<String> iris(OfnDocumentBuilder.Result result) {
        return texts(result.document().get("pojmy").findValues("iri"));
    }

    private static ConformanceIssue only(OfnDocumentBuilder.Result result, Kind kind) {
        List<ConformanceIssue> issues = result.issues().stream().filter(i -> i.kind() == kind).toList();
        assertThat(issues).as("issues of kind " + kind + " in " + result.issues()).hasSize(1);
        return issues.get(0);
    }

    private static List<String> texts(Iterable<JsonNode> nodes) {
        List<String> values = new ArrayList<>();
        nodes.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static List<String> texts(JsonNode node) {
        return texts((Iterable<JsonNode>) node);
    }
}
