package com.dia.validation.global;

import com.dia.validation.ValidationSeverity;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link GlobalRuleMetadata#from} on hand-written shapes: message fallbacks and severity mapping. */
class GlobalRuleMetadataBranchTest {

    private static final String SHAPE = "https://slovník.gov.cz/shacl/globální/test";

    private static GlobalRuleMetadata parse(String body) {
        Model m = ModelFactory.createDefaultModel();
        RDFParser.fromString("""
                @prefix sh: <http://www.w3.org/ns/shacl#> .
                """ + body, Lang.TURTLE).parse(m);
        return GlobalRuleMetadata.from(m).orElseThrow();
    }

    @Test
    void messageMissing_fallsBackToName() {
        GlobalRuleMetadata meta = parse("<" + SHAPE + "> a sh:NodeShape ; sh:name \"Název\" .");

        assertThat(meta.name()).isEqualTo("Název");
        assertThat(meta.message()).isEqualTo("Název");
        assertThat(meta.shapeIri()).isEqualTo(SHAPE);
    }

    @Test
    void blankMessage_fallsBackToName() {
        GlobalRuleMetadata meta = parse("<" + SHAPE + "> a sh:NodeShape ; sh:name \"Název\" ; sh:message \"  \" .");

        assertThat(meta.message()).isEqualTo("Název");
    }

    @Test
    void noMessageNoName_fallsBackToShapeIri() {
        GlobalRuleMetadata meta = parse("<" + SHAPE + "> a sh:NodeShape .");

        assertThat(meta.name()).isNull();
        assertThat(meta.message()).isEqualTo(SHAPE);
        assertThat(meta.severity()).as("no sh:severity defaults to INFO").isEqualTo(ValidationSeverity.INFO);
    }

    @Test
    void blankNameAndNonLiteralMessage_fallBackToShapeIri() {
        GlobalRuleMetadata meta = parse("<" + SHAPE + "> a sh:NodeShape ; sh:name \"\" ; sh:message <https://x/not-a-literal> .");

        assertThat(meta.message()).isEqualTo(SHAPE);
    }

    @Test
    void severityMapping() {
        assertThat(parse("<" + SHAPE + "> a sh:NodeShape ; sh:severity sh:Violation .").severity())
                .isEqualTo(ValidationSeverity.ERROR);
        assertThat(parse("<" + SHAPE + "> a sh:NodeShape ; sh:severity sh:Warning .").severity())
                .isEqualTo(ValidationSeverity.WARNING);
        assertThat(parse("<" + SHAPE + "> a sh:NodeShape ; sh:severity sh:Info .").severity())
                .isEqualTo(ValidationSeverity.INFO);
        assertThat(parse("<" + SHAPE + "> a sh:NodeShape ; sh:severity <https://x/custom> .").severity())
                .isEqualTo(ValidationSeverity.INFO);
        assertThat(parse("<" + SHAPE + "> a sh:NodeShape ; sh:severity \"Violation\" .").severity())
                .as("a literal severity is ignored").isEqualTo(ValidationSeverity.INFO);
    }

    @Test
    void blankNodeShapeIsIgnored() {
        Model m = ModelFactory.createDefaultModel();
        RDFParser.fromString("""
                @prefix sh: <http://www.w3.org/ns/shacl#> .
                [] a sh:NodeShape ; sh:message "anonymous" .
                """, Lang.TURTLE).parse(m);

        assertThat(GlobalRuleMetadata.from(m)).isEmpty();
    }
}
