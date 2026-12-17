package com.dia.conversion.transformer;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.PropertyData;
import com.dia.conversion.data.RelationshipData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.dia.conversion.transformer.ConceptFilters.DO_NOT_IMPORT;
import static com.dia.conversion.transformer.ConceptFilters.DO_NOT_IMPORT_REGEX;
import static org.assertj.core.api.Assertions.assertThat;

class ConceptFilterUtilBranchTest {

    private static final String HIDDEN = DO_NOT_IMPORT + "pojem/skrytý";
    private static final String SHOWN = "https://slovník.gov.cz/test/pojem/viditelný";

    @Test
    void disabledFilter_filtersNothing() {
        ConceptFilterUtil filter = ConceptFilters.withProperties("concept.filter.enabled=false",
                "concept.filter.regex=" + DO_NOT_IMPORT_REGEX);

        assertThat(filter.getConceptFilterPattern()).isNull();
        assertThat(filter.shouldFilterConcept(HIDDEN)).isFalse();
        assertThat(filter.isConceptFiltered(HIDDEN, Map.of())).isFalse();
        assertThat(filter.buildFilteredConceptSet(ontology(), new ConceptFilterUtil.FilterStatistics())).isEmpty();
    }

    @Test
    void enabledFilter_withBlankOrInvalidRegex_filtersNothing() {
        for (String regex : List.of("   ", "[")) {
            ConceptFilterUtil filter = ConceptFilters.enabled(regex);

            assertThat(filter.getConceptFilterPattern()).as(regex).isNull();
            assertThat(filter.shouldFilterConcept("[")).as(regex).isFalse();
        }
        assertThat(ConceptFilters.withProperties("concept.filter.enabled=true").getConceptFilterPattern()).isNull();
    }

    @Test
    void enabledFilter_matchesWholeIdentifiers() {
        ConceptFilterUtil filter = ConceptFilters.enabled(DO_NOT_IMPORT_REGEX);

        assertThat(filter.getConceptFilterPattern().pattern()).isEqualTo(DO_NOT_IMPORT_REGEX);
        assertThat(filter.shouldFilterConcept(HIDDEN)).isTrue();
        assertThat(filter.shouldFilterConcept("x " + HIDDEN)).isFalse();
        assertThat(filter.shouldFilterConcept(null)).isFalse();
    }

    @Test
    void isConceptFiltered_resolvesNamesThroughTheMap_andChecksIrisDirectly() {
        ConceptFilterUtil filter = ConceptFilters.enabled(DO_NOT_IMPORT_REGEX);
        Map<String, String> names = Map.of("Skrytý", HIDDEN, "Viditelný", SHOWN);

        assertThat(filter.isConceptFiltered(null, names)).isFalse();
        assertThat(filter.isConceptFiltered(HIDDEN, names)).isTrue();
        assertThat(filter.isConceptFiltered(SHOWN, names)).isFalse();
        assertThat(filter.isConceptFiltered("Skrytý", names)).isTrue();
        assertThat(filter.isConceptFiltered("Viditelný", names)).isFalse();
        assertThat(filter.isConceptFiltered("Neznámý", names)).isFalse();
    }

    @Test
    void nameToIdentifierMap_skipsElementsWithoutNameOrIdentifier() {
        Map<String, String> map = new ConceptFilterUtil().buildNameToIdentifierMap(ontology());

        assertThat(map).containsExactlyInAnyOrderEntriesOf(Map.of(
                "Třída", HIDDEN + "-třída",
                "Vlastnost", HIDDEN + "-vlastnost",
                "Vztah", HIDDEN + "-vztah",
                "Viditelná třída", SHOWN));
    }

    @Test
    void filteredConceptSet_collectsMatchingIdentifiersAndNames() {
        ConceptFilterUtil filter = ConceptFilters.enabled(DO_NOT_IMPORT_REGEX);
        ConceptFilterUtil.FilterStatistics stats = new ConceptFilterUtil.FilterStatistics();

        assertThat(filter.buildFilteredConceptSet(ontology(), stats))
                .containsExactlyInAnyOrder(HIDDEN + "-třída", HIDDEN + "-vlastnost", HIDDEN + "-vztah");
        assertThat(stats.filteredConceptIdentifiers).hasSize(3);
        assertThat(stats.filteredConceptNames).containsExactlyInAnyOrder("Třída", "Vlastnost", "Vztah");
    }

    private static OntologyData ontology() {
        return OntologyData.builder()
                .classes(List.of(cls("Třída", HIDDEN + "-třída"), cls("Viditelná třída", SHOWN),
                        cls(null, SHOWN + "-bez-názvu"), cls("Bez identifikátoru", null)))
                .properties(List.of(prop("Vlastnost", HIDDEN + "-vlastnost"), prop(null, SHOWN),
                        prop("Bez identifikátoru", null)))
                .relationships(List.of(rel("Vztah", HIDDEN + "-vztah"), rel(null, SHOWN),
                        rel("Bez identifikátoru", null)))
                .build();
    }

    private static ClassData cls(String name, String identifier) {
        ClassData data = new ClassData();
        data.setName(name);
        data.setIdentifier(identifier);
        return data;
    }

    private static PropertyData prop(String name, String identifier) {
        PropertyData data = new PropertyData();
        data.setName(name);
        data.setIdentifier(identifier);
        return data;
    }

    private static RelationshipData rel(String name, String identifier) {
        RelationshipData data = new RelationshipData();
        data.setName(name);
        data.setIdentifier(identifier);
        return data;
    }
}
