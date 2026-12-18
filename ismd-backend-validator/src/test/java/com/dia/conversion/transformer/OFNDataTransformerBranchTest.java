package com.dia.conversion.transformer;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.TransformationResult;
import com.dia.conversion.data.VocabularyMetadata;
import com.dia.exception.ConversionException;
import com.dia.exception.MissingVocabularyNameException;
import com.dia.ofn.OfnConformanceGate;
import com.dia.ofn.OfnRdf;
import com.dia.ofn.OfnSpecification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OFNDataTransformerBranchTest {

    private static final Instant NOW = Instant.parse("2026-03-01T09:15:30.250Z");
    /** {@link #NOW} as written by the converter (Czech local time, whole seconds). */
    private static final String NOW_STAMP = "2026-03-01T10:15:30+01:00";

    private final OFNDataTransformer transformer;

    OFNDataTransformerBranchTest() {
        OfnSpecification specification = OfnSpecification.bundled();
        transformer = new OFNDataTransformer(new OfnDocumentBuilder(new ConceptFilterUtil(), specification),
                new OfnConformanceGate(specification), new OfnRdf(specification), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void missingDataOrMetadata_isRejected() {
        assertThatThrownBy(() -> transformer.transform(null))
                .isExactlyInstanceOf(ConversionException.class).hasMessage("Invalid ontology data");
        OntologyData noMetadata = OntologyData.builder().build();
        assertThatThrownBy(() -> transformer.transform(noMetadata))
                .isExactlyInstanceOf(ConversionException.class).hasMessage("Invalid ontology data");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"  "})
    void missingVocabularyName_isRejected(String name) {
        VocabularyMetadata metadata = metadata();
        metadata.setName(name);

        assertThatThrownBy(() -> transformer.transform(data(metadata)))
                .isInstanceOf(MissingVocabularyNameException.class);
    }

    @Test
    void blankDates_areReplacedWithConversionTime_givenDatesAreKept() {
        VocabularyMetadata blank = metadata();
        blank.setDateOfCreation("  ");
        blank.setDateOfModification(" ");
        VocabularyMetadata given = metadata();
        given.setDateOfCreation("2025-01-01");
        given.setDateOfModification("2025-02-01T08:00:00+01:00");

        TransformationResult blankResult = transformer.transform(data(blank));
        TransformationResult givenResult = transformer.transform(data(given));

        assertThat(blankResult.document().at("/vytvořeno/datum_a_čas").asText()).isEqualTo(NOW_STAMP);
        assertThat(blankResult.document().at("/aktualizováno/datum_a_čas").asText()).isEqualTo(NOW_STAMP);
        assertThat(givenResult.document().at("/vytvořeno/datum").asText()).isEqualTo("2025-01-01");
        assertThat(givenResult.document().at("/aktualizováno/datum_a_čas").asText())
                .isEqualTo("2025-02-01T08:00:00+01:00");
    }

    @Test
    void validNamespace_isUsed_withATrailingDelimiter() {
        VocabularyMetadata metadata = metadata();
        metadata.setNamespace("https://example.org/slovníky");

        TransformationResult result = transformer.transform(data(metadata));

        assertThat(result.effectiveNamespace()).isEqualTo("https://example.org/slovníky/");
        assertThat(result.document().get("iri").asText()).startsWith("https://example.org/slovníky/");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"   ", "není url"})
    void missingOrInvalidNamespace_fallsBackToTheDefault(String namespace) {
        VocabularyMetadata metadata = metadata();
        metadata.setNamespace(namespace);

        assertThat(transformer.transform(data(metadata)).effectiveNamespace()).isEqualTo("https://slovník.gov.cz/");
    }

    private static VocabularyMetadata metadata() {
        VocabularyMetadata metadata = new VocabularyMetadata();
        metadata.setName("test");
        return metadata;
    }

    private static OntologyData data(VocabularyMetadata metadata) {
        ClassData cls = new ClassData();
        cls.setName("Řidič");
        return OntologyData.builder().vocabularyMetadata(metadata).classes(List.of(cls)).build();
    }
}
