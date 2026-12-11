package com.dia.transformer;

import com.dia.conversion.transformer.DuplicateConceptNames;
import com.dia.conversion.transformer.DuplicateConceptNames.Duplicate;
import com.dia.conversion.transformer.OfnDocumentBuilder.SameNameConcept;
import com.dia.exception.DuplicateConceptNamesException;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuplicateConceptNamesTest {

    private static final String PREFIXES = """
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix s: <https://slovník.gov.cz/generický/datový-slovník-ofn-slovníků/pojem/> .
            @prefix ex: <https://slovník.gov.cz/x/pojem/> .
            """;

    @Test
    void sameNameInOneLanguage_isADuplicate() {
        List<Duplicate> duplicates = find("""
                ex:a a s:pojem ; skos:prefLabel "Řidič"@cs .
                ex:b a s:pojem ; skos:prefLabel "Řidič"@cs .
                ex:c a s:pojem ; skos:prefLabel "Vozidlo"@cs .
                """);

        assertEquals(List.of(new Duplicate("Řidič", "cs",
                List.of("https://slovník.gov.cz/x/pojem/a", "https://slovník.gov.cz/x/pojem/b"))), duplicates);
    }

    @Test
    void caseAndWhitespace_doNotMakeNamesDifferent() {
        List<Duplicate> duplicates = find("""
                ex:a a s:pojem ; skos:prefLabel "drží  řidičský průkaz"@cs .
                ex:b a s:pojem ; skos:prefLabel "Drží řidičský průkaz "@cs .
                """);

        assertEquals(1, duplicates.size());
        assertEquals("drží řidičský průkaz", duplicates.get(0).name());
    }

    @Test
    void sameNameInAnotherLanguage_isNotADuplicate() {
        assertTrue(find("""
                ex:a a s:pojem ; skos:prefLabel "Driver"@en , "Řidič"@cs .
                ex:b a s:pojem ; skos:prefLabel "Driver"@cs .
                """).isEmpty());
    }

    @Test
    void resourcesThatAreNotConcepts_areIgnored() {
        assertTrue(find("""
                ex:a a s:pojem ; skos:prefLabel "Řidič"@cs .
                ex:scheme skos:prefLabel "Řidič"@cs .
                """).isEmpty());
    }

    @Test
    void conceptLeftOutForTheSameNameAndIri_countsAsASecondConcept() {
        Model model = ModelFactory.createDefaultModel();
        RDFParser.fromString(PREFIXES + "ex:a a s:pojem ; skos:prefLabel \"Řidič\"@cs .", Lang.TURTLE).parse(model);
        String iri = "https://slovník.gov.cz/x/pojem/a";

        List<Duplicate> duplicates = DuplicateConceptNames.find(model, List.of(new SameNameConcept(iri, "řidič")));

        assertEquals(List.of(new Duplicate("Řidič", "cs", List.of(iri, iri))), duplicates);
    }

    @Test
    void duplicates_areInCzechAlphabeticalOrder() {
        List<Duplicate> duplicates = find("""
                ex:a a s:pojem ; skos:prefLabel "Zákon"@cs .
                ex:b a s:pojem ; skos:prefLabel "Zákon"@cs .
                ex:c a s:pojem ; skos:prefLabel "Člověk"@cs .
                ex:d a s:pojem ; skos:prefLabel "Člověk"@cs .
                ex:e a s:pojem ; skos:prefLabel "Auto"@cs .
                ex:f a s:pojem ; skos:prefLabel "Auto"@cs .
                """);

        assertEquals(List.of("Auto", "Člověk", "Zákon"), duplicates.stream().map(Duplicate::name).toList());
    }

    @Test
    void message_namesFiveAndCountsTheRestInCzech() {
        assertTrue(messageFor(6).contains("„N4“ (2×) a 1 další."), messageFor(6));
        assertTrue(messageFor(10).contains(" a 5 dalších."), messageFor(10));
    }

    private static String messageFor(int count) {
        List<Duplicate> duplicates = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> new Duplicate("N" + i, "cs", List.of("a" + i, "b" + i))).toList();
        return new DuplicateConceptNamesException(duplicates).getMessage();
    }

    private static List<Duplicate> find(String turtle) {
        Model model = ModelFactory.createDefaultModel();
        RDFParser.fromString(PREFIXES + turtle, Lang.TURTLE).parse(model);
        return DuplicateConceptNames.find(model, List.of());
    }
}
