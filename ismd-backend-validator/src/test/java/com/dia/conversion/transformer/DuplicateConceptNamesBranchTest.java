package com.dia.conversion.transformer;

import com.dia.conversion.transformer.DuplicateConceptNames.Duplicate;
import com.dia.conversion.transformer.OfnDocumentBuilder.SameNameConcept;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DuplicateConceptNamesBranchTest {

    private static final String PREFIXES = """
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix s: <https://slovník.gov.cz/generický/datový-slovník-ofn-slovníků/pojem/> .
            @prefix ex: <https://slovník.gov.cz/x/pojem/> .
            """;
    private static final String EX = "https://slovník.gov.cz/x/pojem/";

    @Test
    void sameName_comparesTrimmedCaseInsensitiveNames_andNeverMatchesNull() {
        assertThat(DuplicateConceptNames.sameName(" Řidič  vozidla", "řidič vozidla ")).isTrue();
        assertThat(DuplicateConceptNames.sameName("Řidič", "Vozidlo")).isFalse();
        assertThat(DuplicateConceptNames.sameName(null, "Řidič")).isFalse();
        assertThat(DuplicateConceptNames.sameName("Řidič", null)).isFalse();
    }

    @Test
    void conceptWithTwoSpellingsOfOneName_isNotADuplicateOfItself() {
        assertThat(find("""
                ex:a a s:pojem ; skos:prefLabel "Řidič"@cs , "řidič "@cs .
                """, List.of())).isEmpty();
    }

    @Test
    void blankAndNonLiteralLabels_andBlankNodeConcepts_areIgnored() {
        assertThat(find("""
                ex:a a s:pojem ; skos:prefLabel "  "@cs , ex:jméno .
                ex:b a s:pojem ; skos:prefLabel " "@cs , ex:jméno .
                [] a s:pojem ; skos:prefLabel "Řidič"@cs .
                ex:c a s:pojem ; skos:prefLabel "Řidič"@cs .
                """, List.of())).isEmpty();
    }

    @Test
    void leftOutConcepts_withBlankNames_areIgnored_otherwiseTheyAddToTheirName() {
        List<Duplicate> duplicates = find("""
                ex:a a s:pojem ; skos:prefLabel "Vozidlo"@cs .
                """, List.of(new SameNameConcept(EX + "b", "   "),
                new SameNameConcept(EX + "c", "Řidič"),
                new SameNameConcept(EX + "c", "ŘIDIČ")));

        assertThat(duplicates).containsExactly(new Duplicate("Řidič", "cs", List.of(EX + "c", EX + "c")));
    }

    @Test
    void sameNameInTwoLanguages_isReportedPerLanguage() {
        List<Duplicate> duplicates = find("""
                ex:a a s:pojem ; skos:prefLabel "Car"@en , "Auto"@cs .
                ex:b a s:pojem ; skos:prefLabel "Car"@EN , "Auto"@cs .
                """, List.of());

        assertThat(duplicates).extracting(Duplicate::name, Duplicate::language)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Auto", "cs"),
                        org.assertj.core.groups.Tuple.tuple("Car", "en"));
    }

    private static List<Duplicate> find(String turtle, List<SameNameConcept> leftOut) {
        Model model = ModelFactory.createDefaultModel();
        RDFParser.fromString(PREFIXES + turtle, Lang.TURTLE).parse(model);
        return DuplicateConceptNames.find(model, leftOut);
    }
}
