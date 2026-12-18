package com.dia.conversion.reader.ssp;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.HierarchyData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.PropertyData;
import com.dia.conversion.data.RelationshipData;
import com.dia.conversion.data.VocabularyMetadata;
import com.dia.conversion.reader.ssp.config.SPARQLConfiguration;
import com.dia.conversion.reader.ssp.data.ConceptData;
import com.dia.conversion.reader.ssp.data.DomainRangeInfo;
import com.dia.conversion.reader.ssp.data.PropertyDomainInfo;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Data mapping of {@link SSPReader} against a stub SSP endpoint: the fallback between the concepts queries, the
 * isOwned filter, optional values, skipped rows and the conversion of concepts by their type.
 */
class SSPReaderBranchTest {

    private static final String VOCABULARY = "https://slovník.gov.cz/agendový/a1";
    private static final String POJEM = VOCABULARY + "/pojem/";
    private static final String TYP_OBJEKTU = "https://slovník.gov.cz/základní/pojem/typ-objektu";
    private static final String TYP_VLASTNOSTI = "https://slovník.gov.cz/základní/pojem/typ-vlastnosti";
    private static final String TYP_VZTAHU = "https://slovník.gov.cz/základní/pojem/typ-vztahu";

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ---------- metadata ----------

    @Test
    void metadata_noResult_takesNameFromIri() throws IOException {
        SSPReader reader = reader(Map.of());

        VocabularyMetadata metadata = reader.readVocabularyMetadata(VOCABULARY);

        assertThat(metadata.getName()).isEqualTo("a1");
        assertThat(metadata.getDescription()).isNull();
        assertThat(metadata.getIdentifier()).isEqualTo(VOCABULARY);
        assertThat(metadata.getNamespace()).isEqualTo(VOCABULARY);
    }

    @Test
    void metadata_unboundTitle_takesNameFromIri_resourceDescriptionIsItsIri() throws IOException {
        SSPReader reader = reader(Map.of("title", rows(row("description", uri("https://example.org/popis")))));

        VocabularyMetadata metadata = reader.readVocabularyMetadata(VOCABULARY);

        assertThat(metadata.getName()).isEqualTo("a1");
        assertThat(metadata.getDescription()).isEqualTo("https://example.org/popis");
    }

    @Test
    void metadata_blankNodeValue_isNotAString() throws IOException {
        SSPReader reader = reader(Map.of("title", rows(row("title", literal("Slovník"), "description", bnode()))));

        VocabularyMetadata metadata = reader.readVocabularyMetadata(VOCABULARY);

        assertThat(metadata.getName()).isEqualTo("Slovník");
        assertThat(metadata.getDescription()).isNull();
    }

    // ---------- concepts ----------

    @Test
    void concepts_simpleQueryEmpty_fallsBackToOwnedConceptsQuery() throws IOException {
        SSPReader reader = reader(Map.of("owned", rows(row("concept", uri(POJEM + "osoba"),
                "prefLabel", literal("Osoba")))));

        Map<String, ConceptData> concepts = reader.readSGovOwnedConcepts(VOCABULARY);

        assertThat(concepts).containsOnlyKeys(POJEM + "osoba");
        assertThat(concepts.get(POJEM + "osoba").getName()).isEqualTo("Osoba");
    }

    @Test
    void concepts_bothEmpty_fallBackToComprehensiveQuery_keepingOnlyOwned() throws IOException {
        SSPReader reader = reader(Map.of("comprehensive", rows(
                row("concept", uri(POJEM + "jedna"), "isOwned", literal("1")),
                row("concept", uri(POJEM + "pravda"), "isOwned", literal("true")),
                row("concept", uri(POJEM + "cizí"), "isOwned", literal("false")),
                row("concept", uri(POJEM + "nula"), "isOwned", literal("0")),
                row("concept", uri(POJEM + "bez-příznaku")),
                row("concept", uri(POJEM + "příznak-iri"), "isOwned", uri("https://example.org/ano")))));

        Map<String, ConceptData> concepts = reader.readSGovOwnedConcepts(VOCABULARY);

        assertThat(concepts).containsOnlyKeys(POJEM + "jedna", POJEM + "pravda", POJEM + "bez-příznaku",
                POJEM + "příznak-iri");
        assertThat(concepts.get(POJEM + "jedna").getName()).isEqualTo("jedna");
    }

    @Test
    void concepts_rowsOfOneConcept_areMerged_withOptionalValues() throws IOException {
        String iri = POJEM + "řidič";
        SSPReader reader = reader(Map.of("simple", rows(
                row("concept", uri(iri), "prefLabel", literal("Řidič"), "definition", literal("Kdo řídí"),
                        "source", uri("https://example.org/zákon"), "scopeNote", literal("poznámka"),
                        "altLabel", literal(" šofér ")),
                row("concept", uri(iri), "prefLabel", literal("Řidič"), "definition", literal("Kdo řídí"),
                        "source", uri("https://example.org/zákon"), "scopeNote", literal("poznámka"),
                        "altLabel", literal("   ")))));

        ConceptData concept = reader.readSGovOwnedConcepts(VOCABULARY).get(iri);

        assertThat(concept.getIri()).isEqualTo(iri);
        assertThat(concept.getName()).isEqualTo("Řidič");
        assertThat(concept.getDefinition()).isEqualTo("Kdo řídí");
        assertThat(concept.getSource()).isEqualTo("https://example.org/zákon");
        assertThat(concept.getNote()).isEqualTo("poznámka");
        assertThat(concept.getAlternativeNames()).containsExactly("šofér");
    }

    // ---------- types, domains, hierarchy ----------

    @Test
    void conceptTypes_rowsWithoutBothIris_areSkipped() throws IOException {
        SSPReader reader = reader(Map.of("element", rows(
                row("element", uri(POJEM + "a"), "type", uri(TYP_OBJEKTU)),
                row("element", uri(POJEM + "b")),
                row("type", uri(TYP_OBJEKTU)))));

        Map<String, String> types = reader.readSGovConceptTypes(VOCABULARY, Map.of(POJEM + "a", new ConceptData(),
                POJEM + "c", new ConceptData()));

        assertThat(types).containsExactly(Map.entry(POJEM + "a", TYP_OBJEKTU));
    }

    @Test
    void relationshipDomainRange_optionalEnds_andRowsWithoutRelationshipSkipped() throws IOException {
        SSPReader reader = reader(Map.of("relationship", rows(
                row("relationship", uri(POJEM + "řídí"), "domain", uri(POJEM + "řidič"),
                        "range", uri(POJEM + "vozidlo")),
                row("relationship", uri(POJEM + "jen-doména"), "domain", uri(POJEM + "řidič")),
                row("domain", uri(POJEM + "řidič")))));

        Map<String, DomainRangeInfo> info = reader.readRelationshipDomainRangeInfo(VOCABULARY);

        assertThat(info).containsOnlyKeys(POJEM + "řídí", POJEM + "jen-doména");
        assertThat(info.get(POJEM + "řídí").getRange()).isEqualTo(POJEM + "vozidlo");
        assertThat(info.get(POJEM + "jen-doména").getDomain()).isEqualTo(POJEM + "řidič");
        assertThat(info.get(POJEM + "jen-doména").getRange()).isNull();
    }

    @Test
    void propertyDomain_withLabel_andRowsWithoutPropertySkipped() throws IOException {
        SSPReader reader = reader(Map.of("property", rows(
                row("property", uri(POJEM + "jméno"), "domain", uri(POJEM + "osoba"),
                        "domainLabel", literal("Osoba")),
                row("domain", uri(POJEM + "osoba")))));

        Map<String, PropertyDomainInfo> info = reader.readPropertyDomainInfo(VOCABULARY);

        assertThat(info).containsOnlyKeys(POJEM + "jméno");
        assertThat(info.get(POJEM + "jméno").getDomain()).isEqualTo(POJEM + "osoba");
        assertThat(info.get(POJEM + "jméno").getDomainLabel()).isEqualTo("Osoba");
    }

    @Test
    void hierarchies_labelsOrIriNames_incompleteAndBlankRowsSkipped() throws IOException {
        SSPReader reader = reader(Map.of("child", rows(
                row("child", uri(POJEM + "řidič"), "parent", uri(POJEM + "osoba"),
                        "childLabel", literal("Řidič"), "parentLabel", literal("Osoba")),
                row("child", uri(POJEM + "auto"), "parent", uri(POJEM + "vozidlo")),
                row("child", uri(POJEM + "x")),
                row("parent", uri(POJEM + "osoba")),
                row("child", uri(POJEM + "prázdný"), "parent", uri(POJEM + "osoba"),
                        "childLabel", literal("  ")))));

        List<HierarchyData> hierarchies = reader.readSGovHierarchies(VOCABULARY);

        assertThat(hierarchies).extracting(HierarchyData::getSubClass, HierarchyData::getSuperClass,
                        HierarchyData::getSuperClassIRI)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Řidič", "Osoba", POJEM + "osoba"),
                        org.assertj.core.groups.Tuple.tuple("auto", "vozidlo", POJEM + "vozidlo"));
        assertThat(hierarchies.get(0).getRelationshipId()).isEqualTo(POJEM + "řidič");
        assertThat(hierarchies.get(0).getRelationshipName()).isEqualTo("rdfs:subClassOf");
    }

    // ---------- whole vocabulary ----------

    @Test
    void readOntology_convertsConceptsByType_skippingUntypedAndUnsupported() throws IOException {
        SSPReader reader = reader(Map.of(
                "title", rows(row("title", literal("Slovník"), "description", literal("Popis"))),
                "simple", rows(
                        row("concept", uri(POJEM + "řidič"), "prefLabel", literal("Řidič")),
                        row("concept", uri(POJEM + "jméno"), "prefLabel", literal("Jméno")),
                        row("concept", uri(POJEM + "věk"), "prefLabel", literal("Věk")),
                        row("concept", uri(POJEM + "řídí"), "prefLabel", literal("řídí")),
                        row("concept", uri(POJEM + "vlastní"), "prefLabel", literal("vlastní")),
                        row("concept", uri(POJEM + "netypový"), "prefLabel", literal("Netypový")),
                        row("concept", uri(POJEM + "jiný"), "prefLabel", literal("Jiný"))),
                "element", rows(
                        row("element", uri(POJEM + "řidič"), "type", uri(TYP_OBJEKTU)),
                        row("element", uri(POJEM + "jméno"), "type", uri(TYP_VLASTNOSTI)),
                        row("element", uri(POJEM + "věk"), "type", uri(TYP_VLASTNOSTI)),
                        row("element", uri(POJEM + "řídí"), "type", uri(TYP_VZTAHU)),
                        row("element", uri(POJEM + "vlastní"), "type", uri(TYP_VZTAHU)),
                        row("element", uri(POJEM + "jiný"), "type", uri("https://example.org/jiný-typ"))),
                "relationship", rows(row("relationship", uri(POJEM + "řídí"), "domain", uri(POJEM + "řidič"),
                        "range", uri(POJEM + "vozidlo"))),
                "property", rows(row("property", uri(POJEM + "jméno"), "domain", uri(POJEM + "řidič")))));

        OntologyData data = reader.readOntology(VOCABULARY);

        assertThat(data.getVocabularyMetadata().getName()).isEqualTo("Slovník");
        assertThat(data.getVocabularyMetadata().getDescription()).isEqualTo("Popis");
        assertThat(data.getClasses()).extracting(ClassData::getName).containsExactly("Řidič");
        Map<String, PropertyData> properties = data.getProperties().stream()
                .collect(Collectors.toMap(PropertyData::getName, Function.identity()));
        assertThat(properties).containsOnlyKeys("Jméno", "Věk");
        assertThat(properties.get("Jméno").getDomain()).isEqualTo(POJEM + "řidič");
        assertThat(properties.get("Věk").getDomain()).isNull();
        Map<String, RelationshipData> relationships = data.getRelationships().stream()
                .collect(Collectors.toMap(RelationshipData::getName, Function.identity()));
        assertThat(relationships).containsOnlyKeys("řídí", "vlastní");
        assertThat(relationships.get("řídí").getDomain()).isEqualTo(POJEM + "řidič");
        assertThat(relationships.get("řídí").getRange()).isEqualTo(POJEM + "vozidlo");
        assertThat(relationships.get("vlastní").getDomain()).isNull();
        assertThat(relationships.get("vlastní").getRange()).isNull();
    }

    // ---------- conversion of one concept ----------

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "Právnický subjekt, Subjekt práva",
            "Fyzická osoba, Subjekt práva",
            "Objekt řízení, Objekt práva",
            "Vozidlo, null"})
    void classType_isGuessedFromName(String name, String expectedType) {
        ConceptData concept = concept(name);

        ClassData classData = new SSPReader(new SPARQLConfiguration()).convertToClassData(concept, POJEM + "x");

        assertThat(classData.getType()).isEqualTo(expectedType);
    }

    @Test
    void alternativeNames_areJoinedForEveryKind() {
        SSPReader reader = new SSPReader(new SPARQLConfiguration());
        ConceptData concept = concept("Řidič");
        concept.addAlternativeName("šofér");
        concept.addAlternativeName("vozka");

        assertThat(reader.convertToClassData(concept, POJEM + "x").getAlternativeName()).isEqualTo("šofér;vozka");
        assertThat(reader.convertToPropertyData(concept, POJEM + "x", null).getAlternativeName())
                .isEqualTo("šofér;vozka");
        assertThat(reader.convertToRelationshipData(concept, POJEM + "x", null).getAlternativeName())
                .isEqualTo("šofér;vozka");
        assertThat(reader.convertToClassData(concept("Bez"), POJEM + "y").getAlternativeName()).isNull();
    }

    @Test
    void propertyDomainInfoWithoutDomain_leavesDomainUnset() {
        PropertyDomainInfo onlyLabel = new PropertyDomainInfo();
        onlyLabel.setDomainLabel("Osoba");
        PropertyDomainInfo onlyDomain = new PropertyDomainInfo();
        onlyDomain.setDomain(POJEM + "osoba");
        SSPReader reader = new SSPReader(new SPARQLConfiguration());

        assertThat(reader.convertToPropertyData(concept("Jméno"), POJEM + "jméno", onlyLabel).getDomain()).isNull();
        assertThat(reader.convertToPropertyData(concept("Jméno"), POJEM + "jméno", onlyDomain).getDomain())
                .isEqualTo(POJEM + "osoba");
    }

    @Test
    void relationshipDomainRange_eachEndIsOptional() {
        DomainRangeInfo onlyRange = new DomainRangeInfo();
        onlyRange.setRange(POJEM + "vozidlo");
        SSPReader reader = new SSPReader(new SPARQLConfiguration());

        RelationshipData relationship = reader.convertToRelationshipData(concept("řídí"), POJEM + "řídí", onlyRange);

        assertThat(relationship.getDomain()).isNull();
        assertThat(relationship.getRange()).isEqualTo(POJEM + "vozidlo");

        DomainRangeInfo onlyDomain = new DomainRangeInfo();
        onlyDomain.setDomain(POJEM + "řidič");
        RelationshipData other = reader.convertToRelationshipData(concept("řídí"), POJEM + "řídí", onlyDomain);

        assertThat(other.getDomain()).isEqualTo(POJEM + "řidič");
        assertThat(other.getRange()).isNull();
    }

    @Test
    void conceptData_alternativeNames_ignoreNullAndBlank_andAreTrimmed() {
        ConceptData concept = new ConceptData();

        concept.addAlternativeName(null);
        concept.addAlternativeName("  ");
        concept.addAlternativeName("  šofér ");

        assertThat(concept.getAlternativeNames()).containsExactly("šofér");
    }

    private static ConceptData concept(String name) {
        ConceptData concept = new ConceptData();
        concept.setName(name);
        return concept;
    }

    // ---------- stub ----------

    /**
     * A reader whose stub endpoint answers each query kind (title, simple, owned, comprehensive, element,
     * relationship, property, child) with the given body, and every other query with no rows.
     */
    private SSPReader reader(Map<String, String> answers) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sparql", exchange -> respond(exchange,
                answers.getOrDefault(kind(query(exchange)), rows())));
        server.start();

        SPARQLConfiguration config = new SPARQLConfiguration();
        config.setSparqlEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/sparql");
        config.setTimeoutMs(5_000);
        return new SSPReader(config);
    }

    private static String kind(String query) {
        if (asks(query, "title")) return "title";
        if (asks(query, "isOwned")) return "comprehensive";
        if (asks(query, "thesaurus")) return "owned";
        if (asks(query, "concept")) return "simple";
        if (asks(query, "element")) return "element";
        if (asks(query, "relationship")) return "relationship";
        if (asks(query, "property")) return "property";
        if (asks(query, "child")) return "child";
        return "other";
    }

    private static boolean asks(String query, String var) {
        return Pattern.compile("\\?" + var + "\\b").matcher(query).find();
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/sparql-results+json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String query(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String raw = exchange.getRequestURI().getRawQuery();
        return URLDecoder.decode(body + "&" + (raw == null ? "" : raw), StandardCharsets.UTF_8);
    }

    private static String rows(Map<?, ?>... rows) {
        List<String> vars = new ArrayList<>();
        List<String> bindings = new ArrayList<>();
        for (Map<?, ?> row : rows) {
            List<String> parts = new ArrayList<>();
            row.forEach((k, v) -> {
                if (!vars.contains(k.toString())) {
                    vars.add(k.toString());
                }
                parts.add("\"" + k + "\":" + v);
            });
            bindings.add("{" + String.join(",", parts) + "}");
        }
        String head = vars.stream().map(v -> "\"" + v + "\"").collect(Collectors.joining(","));
        return "{\"head\":{\"vars\":[" + head + "]},\"results\":{\"bindings\":[" + String.join(",", bindings) + "]}}";
    }

    private static Map<String, String> row(String... varsAndValues) {
        Map<String, String> row = new LinkedHashMap<>();
        for (int i = 0; i < varsAndValues.length; i += 2) {
            row.put(varsAndValues[i], varsAndValues[i + 1]);
        }
        return row;
    }

    private static String uri(String iri) {
        return "{\"type\":\"uri\",\"value\":\"" + iri + "\"}";
    }

    private static String literal(String text) {
        return "{\"type\":\"literal\",\"value\":\"" + text + "\"}";
    }

    private static String bnode() {
        return "{\"type\":\"bnode\",\"value\":\"b0\"}";
    }
}
