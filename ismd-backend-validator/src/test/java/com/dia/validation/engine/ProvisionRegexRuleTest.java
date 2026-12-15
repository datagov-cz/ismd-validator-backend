package com.dia.validation.engine;

import com.dia.validation.support.EnabledIfRulesEnabled;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.validation.ReportEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.io.StringReader;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real {@code local-charakteristika-hodnota-regex.ttl} rule file against small Turtle inputs.
 * The converter writes ELI provisions as {@code https://opendata.eselpoint.gov.cz/esel-esb/eli/...}; the rule
 * used to accept only {@code https://slovník.gov.cz/legislativní/...}, so every converted source failed it.
 */
@EnabledIfRulesEnabled("local-charakteristika-hodnota-regex")
class ProvisionRegexRuleTest {

    private static final String RULE_FILE = "validation/rules/local-charakteristika-hodnota-regex.ttl";
    private static final String SHAPE = "https://slovník.gov.cz/shacl/lokální/charakteristika-hodnota-regex";

    private static final String PREFIXES = """
            @prefix slovníky: <https://slovník.gov.cz/generický/datový-slovník-ofn-slovníků/pojem/> .
            @prefix ex: <https://example.com/slovnik/pojem/> .
            """;

    private static Shapes shapes;

    @BeforeAll
    static void loadRule() throws Exception {
        Model shapesModel = ModelFactory.createDefaultModel();
        try (InputStream is = ProvisionRegexRuleTest.class.getClassLoader().getResourceAsStream(RULE_FILE)) {
            shapesModel.read(is, null, "TTL");
        }
        shapes = Shapes.parse(shapesModel.getGraph());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://opendata.eselpoint.gov.cz/esel-esb/eli/cz/sb/2025/417/2026-01-01/dokument/norma/par_1",
            "https://opendata.eselpoint.gov.cz/esel-esb/eli/cz/sb/2006/187/2026-04-01/dokument/norma/cast_5/hlava_4/dil_3/par_122/odst_4/pism_t",
            "https://opendata.eselpoint.cz/esel-esb/eli/cz/sb/1999/106/2024-01-01/dokument/norma/cast_1/par_3a/odst_3",
            "https://opendata.eselpoint.gov.cz/esel-esb/eli/cz/sb/2025/323/2026-01-01/dokument/norma",
            "https://slovník.gov.cz/legislativní/sbírka/111/2009/pojem/neveřejný-údaj"
    })
    void validProvision_isNotReported(String provision) {
        assertThat(validate(provision, "definující-ustanovení")).isEmpty();
        assertThat(validate(provision, "související-ustanovení")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://e-sbirka.gov.cz/eli/cz/sb/2025/417/2026-01-01/dokument/norma/par_1",
            "https://opendata.eselpoint.gov.cz/esel-esb/eli/cz/sb/2025/417/dokument/norma/par_1",
            "https://opendata.eselpoint.gov.cz/esel-esb/eli/cz/sb/2025/417/2026-01-01/dokument/norma/par_1/",
            "https://example.com/zakon"
    })
    void invalidProvision_isReported(String provision) {
        Collection<ReportEntry> entries = validate(provision, "definující-ustanovení");

        assertThat(entries).hasSize(1);
        ReportEntry entry = entries.iterator().next();
        assertThat(entry.source().getURI()).isEqualTo(SHAPE);
        assertThat(entry.focusNode().getURI()).isEqualTo("https://example.com/slovnik/pojem/adresa");
        assertThat(entry.value().getURI()).isEqualTo(provision);
    }

    private Collection<ReportEntry> validate(String provision, String property) {
        Model data = ModelFactory.createDefaultModel();
        data.read(new StringReader(PREFIXES + """
                ex:adresa a slovníky:pojem ;
                    slovníky:%s <%s> .
                """.formatted(property, provision)), null, "TTL");
        return List.copyOf(ShaclValidator.get().validate(shapes, data.getGraph()).getEntries());
    }
}
