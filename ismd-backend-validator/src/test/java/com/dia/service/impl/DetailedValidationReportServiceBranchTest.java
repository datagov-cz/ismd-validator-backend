package com.dia.service.impl;

import com.dia.exception.ValidationException;
import com.dia.validation.ValidationResult;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.data.ConceptValidationDto;
import com.dia.validation.data.DetailedValidationReportDto;
import com.dia.validation.data.ISMDValidationReport;
import com.dia.validation.data.OntologyInfoDto;
import com.dia.validation.data.RuleViolationDto;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DetailedValidationReportServiceBranchTest {

    private final DetailedValidationReportServiceImpl service = new DetailedValidationReportServiceImpl();

    private static Model ttl(String ttl) {
        Model m = ModelFactory.createDefaultModel();
        RDFParser.fromString(ttl, Lang.TURTLE).parse(m);
        return m;
    }

    @Test
    void untaggedOntologyNameAndDescription_areFiledUnderCzech() {
        Model model = ttl("""
                @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
                @prefix dct: <http://purl.org/dc/terms/> .
                <https://slovník.gov.cz/a> a skos:ConceptScheme ;
                    skos:prefLabel "Slovník bez jazyka", "Vocabulary"@en ;
                    dct:description "Popis bez jazyka" .
                """);

        DetailedValidationReportDto dto = service.generateDetailedReport(ISMDValidationReport.empty(), model);

        assertThat(dto.ontology().name()).containsEntry("cs", "Slovník bez jazyka").containsEntry("en", "Vocabulary");
        assertThat(dto.ontology().description()).containsEntry("cs", "Popis bez jazyka");
    }

    @Test
    void owlOntologyIsAlsoAVocabulary() {
        Model model = ttl("""
                @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
                <https://slovník.gov.cz/b> a <http://www.w3.org/2002/07/owl#Ontology> ;
                    skos:prefLabel "Ontologie"@cs .
                """);

        assertThat(service.generateDetailedReport(ISMDValidationReport.empty(), model).ontology().name())
                .containsExactly(Map.entry("cs", "Ontologie"));
    }

    @Test
    void resultsWithoutFocusNode_areLeftOut_andSeveritiesMapToLevels() {
        ISMDValidationReport report = new ISMDValidationReport(List.of(
                new ValidationResult(ValidationSeverity.WARNING, "warn", "https://slovník.gov.cz/shacl/lokální/W",
                        "https://slovník.gov.cz/a/pojem/x", null, "v1"),
                new ValidationResult(ValidationSeverity.INFO, "info", "unknown-rule",
                        "https://slovník.gov.cz/a/pojem/x", null, null),
                new ValidationResult(ValidationSeverity.ERROR, "no focus", "r", null, null, null)),
                Instant.now());

        DetailedValidationReportDto dto = service.generateDetailedReport(report, ModelFactory.createDefaultModel());

        assertThat(dto.ontology().name()).containsExactly(Map.entry("cs", "Neznámý slovník"));
        assertThat(dto.validation()).containsOnlyKeys("https://slovník.gov.cz/a/pojem/x");
        Map<String, RuleViolationDto> violations = dto.validation().get("https://slovník.gov.cz/a/pojem/x").violations();
        assertThat(violations.get("https://slovník.gov.cz/shacl/lokální/w"))
                .isEqualTo(new RuleViolationDto("https://slovník.gov.cz/shacl/lokální/W", "warn", "Střední",
                        "http://www.w3.org/ns/shacl#Warning", "v1"));
        assertThat(violations.values()).anySatisfy(v -> {
            assertThat(v.name()).isEqualTo("Neznámé pravidlo");
            assertThat(v.level()).isEqualTo("Nízká");
            assertThat(v.severity()).isEqualTo("http://www.w3.org/ns/shacl#Info");
        });
        assertThat(violations.keySet()).anyMatch(k -> k.startsWith("violation-rule-"));
    }

    @Test
    void csv_conceptWithoutViolations_andIrisWithoutUsableLocalName() {
        Map<String, ConceptValidationDto> validation = new LinkedHashMap<>();
        validation.put("https://slovník.gov.cz/a/pojem/clean", new ConceptValidationDto("c", Map.of()));
        validation.put("urn:isbn:123", new ConceptValidationDto("u", Map.of("r", new RuleViolationDto(
                "rule", "  ", "Vysoká", "http://www.w3.org/ns/shacl#Violation", null))));
        validation.put("https://slovník.gov.cz/a/", new ConceptValidationDto("t", Map.of()));
        DetailedValidationReportDto dto = new DetailedValidationReportDto(new OntologyInfoDto(Map.of(), Map.of()), validation);

        String[] lines = service.generateCSV(dto).split("\n");

        assertThat(lines).hasSize(4);
        assertThat(lines[1]).isEqualTo("https://slovník.gov.cz/a/pojem/clean,clean,,,,,,No violations found,");
        assertThat(lines[2]).as("no '/' or '#': whole IRI is the name; blank text becomes empty")
                .isEqualTo("urn:isbn:123,urn:isbn:123,r,rule,,http://www.w3.org/ns/shacl#Violation,Vysoká,,");
        assertThat(lines[3]).as("trailing slash: whole IRI is the name")
                .startsWith("https://slovník.gov.cz/a/,https://slovník.gov.cz/a/,");
    }

    @Test
    void normalizeString_guardsFormulasOnly() {
        assertThat(DetailedValidationReportServiceImpl.normalizeString(null)).isEmpty();
        assertThat(DetailedValidationReportServiceImpl.normalizeString("   ")).isEmpty();
        assertThat(DetailedValidationReportServiceImpl.normalizeString("=SUM(A1)")).isEqualTo("'=SUM(A1)");
        assertThat(DetailedValidationReportServiceImpl.normalizeString("plain")).isEqualTo("plain");
    }

    @Test
    void ttlFile_isParsedForOntologyInfo() {
        MockMultipartFile file = new MockMultipartFile("file", "v.ttl", "text/turtle", """
                @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
                <https://slovník.gov.cz/a> a skos:ConceptScheme ; skos:prefLabel "Ze souboru"@cs .
                """.getBytes(StandardCharsets.UTF_8));

        assertThat(service.generateDetailedReportFromTtlFile(ISMDValidationReport.empty(), file).ontology().name())
                .containsEntry("cs", "Ze souboru");
    }

    @Test
    void invalidTtlFile_isValidationException() {
        MockMultipartFile file = new MockMultipartFile("file", "v.ttl", "text/turtle",
                "this is not turtle".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.generateDetailedReportFromTtlFile(ISMDValidationReport.empty(), file))
                .isInstanceOf(ValidationException.class)
                .hasMessageStartingWith("Invalid TTL syntax")
                .hasMessageNotContaining("Failed to generate detailed report");
    }
}
