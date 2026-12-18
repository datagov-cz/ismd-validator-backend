package com.dia.validation.global;

import com.dia.validation.GlobalValidationStatus;
import com.dia.validation.ValidationResult;
import com.dia.validation.config.RuleManager;
import com.dia.validation.data.ISMDValidationReport;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Edge cases of {@link GlobalValidationEngine} not covered by {@link GlobalValidationEngineTest}: unknown rule names,
 * rules with no candidates, partial corpus hits, language mismatches, label preference and candidate extraction.
 */
class GlobalValidationEngineBranchTest {

    private static final String POJEM_TYPE =
            "https://slovník.gov.cz/generický/datový-slovník-ofn-slovníků/pojem/pojem";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String A = "https://slovník.gov.cz/a";
    private static final String B = "https://slovník.gov.cz/b";

    private CorpusSparqlClient client;
    private RuleManager ruleManager;
    private GlobalValidationEngine engine;

    @BeforeEach
    void setUp() {
        client = mock(CorpusSparqlClient.class);
        ruleManager = mock(RuleManager.class);
        engine = new GlobalValidationEngine(client, ruleManager);
        when(client.isConfigured()).thenReturn(true);
        lenient().when(client.findExistingIris(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(Set.of());
        lenient().when(client.fetchCorpusLabels(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(List.of());
        lenient().when(client.findOtherIrisByLabel(any(), anyString(), any(), any(CorpusLookupTracker.class)))
                .thenReturn(Map.of());
    }

    private static Model loadRule(String ruleName) {
        Model model = ModelFactory.createDefaultModel();
        try (InputStream in = GlobalValidationEngineBranchTest.class.getClassLoader()
                .getResourceAsStream("validation/rules/" + ruleName + ".ttl")) {
            model.read(in, null, "TTL");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return model;
    }

    private void enable(String... ruleNames) {
        when(ruleManager.getEnabledGlobalRuleNames()).thenReturn(new LinkedHashSet<>(List.of(ruleNames)));
        for (String name : ruleNames) {
            lenient().when(ruleManager.getRuleModel(name)).thenReturn(Optional.of(loadRule(name)));
        }
    }

    private static void concept(Model m, String iri, String lang, String label) {
        Resource r = m.createResource(iri);
        m.add(r, RDF.type, m.createResource(POJEM_TYPE));
        if (label != null) {
            m.add(r, m.createProperty(SKOS + "prefLabel"), m.createLiteral(label, lang));
        }
    }

    @Test
    void enabledRuleWithoutKnownKind_isSkipped() {
        when(ruleManager.getEnabledGlobalRuleNames()).thenReturn(Set.of("global-unknown-rule"));
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, "cs", "Osoba");

        ISMDValidationReport report = engine.validate(upload);

        assertThat(report.results()).isEmpty();
        assertThat(report.global().status()).isEqualTo(GlobalValidationStatus.OK);
        verify(ruleManager, never()).getRuleModel(anyString());
    }

    @Test
    void vocabularyRule_withoutVocabularyCandidates_queriesNothing() {
        enable("global-slovník-se-stejným-iri");
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, "cs", "Osoba"); // a concept, but no skos:ConceptScheme

        assertThat(engine.validate(upload).results()).isEmpty();
        verify(client, never()).findExistingIris(any(), anyString(), any(CorpusLookupTracker.class));
    }

    @Test
    void vocabularySameIri_queriesConceptSchemeType_andCollectsDctTitle() {
        enable("global-slovník-se-stejným-iri");
        Model upload = ModelFactory.createDefaultModel();
        Resource vocab = upload.createResource(A);
        upload.add(vocab, RDF.type, upload.createResource(SKOS + "ConceptScheme"));
        upload.add(vocab, upload.createProperty("http://purl.org/dc/terms/title"), "Slovník", "cs");
        when(client.findExistingIris(any(), org.mockito.ArgumentMatchers.eq(CorpusSparqlClient.TYPE_CONCEPT_SCHEME),
                any(CorpusLookupTracker.class))).thenReturn(Set.of(A));

        List<ValidationResult> results = engine.validate(upload).results();

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.focusNodeUri()).isEqualTo(A);
            assertThat(r.ruleName()).contains("slovník-se-stejným-iri");
            assertThat(r.nkdResource().iri()).isEqualTo(A);
            assertThat(r.nkdResource().prefLabel()).as("corpus published no label").isNull();
        });
    }

    @Test
    void sameIri_reportsOnlyTheUploadedIrisThatExistInTheCorpus() {
        enable("global-pojem-se-stejným-iri");
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, "cs", "Osoba");
        concept(upload, B, "cs", "Věc");
        when(client.findExistingIris(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(Set.of(B));

        List<ValidationResult> results = engine.validate(upload).results();

        assertThat(results).extracting(ValidationResult::focusNodeUri).containsExactly(B);
    }

    @Test
    void sameIriDiffName_onlyComparesLabelsInTheSameLanguage_andPrefersCzechCorpusLabel() {
        enable("global-pojem-se-stejným-iri-jiným-názvem");
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, "en", "Human");     // corpus has a different en label -> hit
        concept(upload, B, "de", "Mensch");    // corpus has no de label for B -> no hit
        when(client.fetchCorpusLabels(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(List.of(
                new CorpusSparqlClient.IriLabel(A, "en", "Person"),
                new CorpusSparqlClient.IriLabel(A, "cs", "Osoba"),
                new CorpusSparqlClient.IriLabel(A, "sk", "Osoba-sk"),
                new CorpusSparqlClient.IriLabel(B, "cs", "Věc")));

        List<ValidationResult> results = engine.validate(upload).results();

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.focusNodeUri()).isEqualTo(A);
            assertThat(r.value()).isEqualTo("Person");
            assertThat(r.nkdResource().iri()).isEqualTo(A);
            assertThat(r.nkdResource().prefLabel()).as("cs wins, a later non-cs label does not replace it")
                    .isEqualTo("Osoba");
        });
    }

    @Test
    void sameIriDiffName_matchingLabelInSameLanguage_isNotAHit() {
        enable("global-pojem-se-stejným-iri-jiným-názvem");
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, "cs", "Osoba");
        when(client.fetchCorpusLabels(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(List.of(
                new CorpusSparqlClient.IriLabel(A, "cs", "Osoba")));

        assertThat(engine.validate(upload).results()).isEmpty();
    }

    @Test
    void diffIriSameName_ignoresUnlabelledNodesAndEmptyHitLists() {
        enable("global-pojem-s-jiným-iri-stejným-názvem");
        Model upload = ModelFactory.createDefaultModel();
        concept(upload, A, null, null);           // no labels at all
        concept(upload, B, "cs", "Věc");          // label maps to an empty hit list
        Resource c = upload.createResource("https://slovník.gov.cz/c");
        upload.add(c, RDF.type, upload.createResource(SKOS + "Concept"));
        upload.add(c, upload.createProperty(SKOS + "prefLabel"), "Osoba", "cs");
        when(client.findOtherIrisByLabel(any(), anyString(), any(), any(CorpusLookupTracker.class))).thenReturn(Map.of(
                new CandidateNode.Label("cs", "Věc"), List.of(),
                new CandidateNode.Label("cs", "Osoba"), List.of("https://slovník.gov.cz/other")));
        when(client.fetchCorpusLabels(any(), anyString(), any(CorpusLookupTracker.class))).thenReturn(List.of(
                new CorpusSparqlClient.IriLabel("https://slovník.gov.cz/other", "en", "Person")));

        List<ValidationResult> results = engine.validate(upload).results();

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.focusNodeUri()).isEqualTo("https://slovník.gov.cz/c");
            assertThat(r.value()).isEqualTo("https://slovník.gov.cz/other");
            assertThat(r.nkdResource().prefLabel()).isEqualTo("Person");
        });
    }

    @Test
    void candidateExtraction_skipsBlankNodesAndNonLiteralLabels() {
        enable("global-pojem-s-jiným-iri-stejným-názvem");
        Model upload = ModelFactory.createDefaultModel();
        Resource blank = upload.createResource();
        upload.add(blank, RDF.type, upload.createResource(SKOS + "Concept"));
        upload.add(blank, upload.createProperty(SKOS + "prefLabel"), "Anonym", "cs");
        Resource named = upload.createResource(A);
        upload.add(named, RDF.type, upload.createResource(POJEM_TYPE));
        upload.add(named, upload.createProperty(SKOS + "prefLabel"), upload.createResource("https://x/iri-label"));
        upload.add(named, upload.createProperty("http://www.w3.org/2000/01/rdf-schema#label"), "Osoba");

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<Set<CandidateNode.Label>> labels = org.mockito.ArgumentCaptor.forClass(Set.class);
        engine.validate(upload);

        verify(client).findOtherIrisByLabel(labels.capture(), anyString(), any(), any(CorpusLookupTracker.class));
        assertThat(labels.getValue()).as("blank node and IRI-valued label are not candidates; untagged lang is \"\"")
                .containsExactly(new CandidateNode.Label("", "Osoba"));
    }
}
