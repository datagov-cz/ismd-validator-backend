package com.dia.validation.engine;

import com.dia.enums.ErrorCode;
import com.dia.exception.ValidationRunException;
import com.dia.validation.ValidationResult;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.config.RuleManager;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.data.ISMDValidationReport;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * How {@link SHACLRuleEngine} turns Jena report entries into results (severity, rule IRI, focus node, value), and
 * the targeted {@link SHACLRuleEngine#validateWithRules} entry point.
 */
class SHACLRuleEngineBranchTest {

    private static final String PREFIXES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.org/> .
            """;

    /** URI property shape outside the slovník SHACL namespace, sh:Info, value is an IRI where a literal is required. */
    private static final String INFO_FOREIGN_SHAPE = PREFIXES + """
            <https://example.org/shape/thing> a sh:NodeShape ; sh:targetClass ex:Thing ;
                sh:property <https://example.org/shape/ref> .
            <https://example.org/shape/ref> a sh:PropertyShape ; sh:path ex:ref ; sh:nodeKind sh:Literal ;
                sh:severity sh:Info ; sh:message "ref must be a literal" .
            """;

    /** URI property shape in the slovník namespace, sh:Warning, value is a blank node where an IRI is required. */
    private static final String WARNING_SLOVNIK_SHAPE = PREFIXES + """
            <https://slovník.gov.cz/shacl/lokální/node> a sh:NodeShape ; sh:targetClass ex:Other ;
                sh:property <https://slovník.gov.cz/shacl/lokální/ref-iri> .
            <https://slovník.gov.cz/shacl/lokální/ref-iri> a sh:PropertyShape ; sh:path ex:ref ; sh:nodeKind sh:IRI ;
                sh:severity sh:Warning ; sh:message "ref must be an IRI" .
            """;

    private final ValidationConfiguration config = new ValidationConfiguration();
    private final RuleManager ruleManager = mock(RuleManager.class);
    private SHACLRuleEngine engine;

    @BeforeEach
    void setUp() {
        config.setPoolSize(1);
        config.setQueueTimeoutMs(5_000);
        config.setTimeoutMs(10_000);
        when(ruleManager.getRuleModel("info")).thenReturn(Optional.of(parse(INFO_FOREIGN_SHAPE)));
        when(ruleManager.getRuleModel("warning")).thenReturn(Optional.of(parse(WARNING_SLOVNIK_SHAPE)));
        when(ruleManager.getRuleModel("missing")).thenReturn(Optional.empty());
        engine = new SHACLRuleEngine(config, ruleManager);
    }

    @AfterEach
    void tearDown() {
        engine.shutdown();
    }

    private static Model parse(String ttl) {
        Model m = ModelFactory.createDefaultModel();
        RDFParser.fromString(ttl, Lang.TURTLE).parse(m);
        return m;
    }

    @Test
    void infoEntryFromForeignShape_isUnknownRule_withIriValue() {
        Model data = parse(PREFIXES + "ex:t1 a ex:Thing ; ex:ref ex:target .");

        ISMDValidationReport report = engine.validateWithRules(data, List.of("info", "missing"));

        assertThat(report.results()).singleElement().satisfies(r -> {
            assertThat(r.severity()).isEqualTo(ValidationSeverity.INFO);
            assertThat(r.ruleName()).isEqualTo("https://slovník.gov.cz/shacl/globální/unknown-rule");
            assertThat(r.focusNodeUri()).isEqualTo("https://example.org/t1");
            assertThat(r.resultPathUri()).contains("https://example.org/ref");
            assertThat(r.value()).isEqualTo("https://example.org/target");
            assertThat(r.message()).isEqualTo("ref must be a literal");
        });
    }

    @Test
    void warningEntryFromSlovnikShape_keepsShapeIri_andRendersBlankNodes() {
        Model data = parse(PREFIXES + "[] a ex:Other ; ex:ref [] .");

        ISMDValidationReport report = engine.validateWithRules(data, List.of("warning"));

        ValidationResult r = report.results().get(0);
        assertThat(report.results()).hasSize(1);
        assertThat(r.severity()).isEqualTo(ValidationSeverity.WARNING);
        assertThat(r.ruleName()).isEqualTo("https://slovník.gov.cz/shacl/lokální/ref-iri");
        assertThat(r.focusNodeUri()).as("blank focus node is rendered, not dropped").isNotBlank();
        assertThat(r.value()).as("blank value is rendered, not dropped").isNotBlank();
    }

    @Test
    void literalValue_isItsLexicalForm() {
        Model data = parse(PREFIXES + "ex:o1 a ex:Other ; ex:ref \"just text\"@cs .");

        ISMDValidationReport report = engine.validateWithRules(data, List.of("warning"));

        assertThat(report.results()).singleElement()
                .satisfies(r -> assertThat(r.value()).isEqualTo("just text"));
    }

    @Test
    void conformingData_givesEmptyReport() {
        Model data = parse(PREFIXES + "ex:t1 a ex:Thing ; ex:ref \"ok\" .");

        assertThat(engine.validateWithRules(data, List.of("info", "warning")).results()).isEmpty();
    }

    @Test
    void onlyUnknownRuleNames_isEmptyReport() {
        Model data = parse(PREFIXES + "ex:t1 a ex:Thing ; ex:ref ex:target .");

        assertThat(engine.validateWithRules(data, List.of("missing")).results()).isEmpty();
        assertThat(engine.validateWithRules(data, List.of()).results()).isEmpty();
    }

    @Test
    void customSeverityAndBlankMessage_fallBackToInfoAndGenericMessage() {
        when(ruleManager.getRuleModel("custom")).thenReturn(Optional.of(parse(PREFIXES + """
                <https://slovník.gov.cz/shacl/lokální/custom> a sh:NodeShape ; sh:targetClass ex:Thing ;
                    sh:property <https://slovník.gov.cz/shacl/lokální/custom-ref> .
                <https://slovník.gov.cz/shacl/lokální/custom-ref> a sh:PropertyShape ; sh:path ex:ref ;
                    sh:minCount 1 ; sh:severity ex:Critical ; sh:message "   " .
                """)));
        Model data = parse(PREFIXES + "ex:t1 a ex:Thing .");

        ISMDValidationReport report = engine.validateWithRules(data, List.of("custom"));

        assertThat(report.results()).singleElement().satisfies(r -> {
            assertThat(r.severity()).as("unknown severity IRI").isEqualTo(ValidationSeverity.INFO);
            assertThat(r.message()).isEqualTo("Validation constraint violation");
            assertThat(r.value()).isNull();
            assertThat(r.ruleName()).isEqualTo("https://slovník.gov.cz/shacl/lokální/custom-ref");
        });
    }

    @Test
    void failureWhileCombiningRules_isEngineFailure() {
        when(ruleManager.getRuleModel("broken")).thenThrow(new IllegalStateException("rule store down"));

        assertThatThrownBy(() -> engine.validateWithRules(ModelFactory.createDefaultModel(), List.of("broken")))
                .isInstanceOfSatisfying(ValidationRunException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ENGINE_FAILED);
                    assertThat(e.getCause()).hasMessage("rule store down");
                });
    }

    @Test
    void runFailureInTargetedValidation_isRethrownUnchanged() {
        engine.shutdown();
        engine = new SHACLRuleEngine(config, ruleManager) {
            @Override
            ISMDValidationReport executeValidation(Model dataModel, Model shapesModel,
                                                   java.util.function.BooleanSupplier cancelled) {
                throw new IllegalStateException("jena blew up");
            }
        };

        assertThatThrownBy(() -> engine.validateWithRules(ModelFactory.createDefaultModel(), List.of("info")))
                .isInstanceOfSatisfying(ValidationRunException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ENGINE_FAILED);
                    assertThat(e.getCause()).hasMessage("jena blew up");
                });
    }
}
