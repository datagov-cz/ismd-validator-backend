package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.PropertyData;
import com.dia.conversion.data.RelationshipData;
import com.dia.conversion.data.VocabularyMetadata;
import com.dia.exception.ExcelReadingException;
import com.dia.exception.MissingVocabularyNameException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataValidatorBranchTest {

    private final DataValidator validator = new DataValidator();

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void vocabularyWithoutName_isRejected(String name) {
        VocabularyMetadata metadata = new VocabularyMetadata();
        metadata.setName(name);
        OntologyData data = OntologyData.builder().vocabularyMetadata(metadata).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(MissingVocabularyNameException.class)
                .hasMessageContaining("nemá vyplněný název");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"  "})
    void classWithoutName_isRejected(String name) {
        ClassData cls = new ClassData();
        cls.setName(name);
        OntologyData data = base().classes(List.of(cls)).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("je pojem bez názvu");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"  "})
    void propertyWithoutName_isRejected(String name) {
        PropertyData property = new PropertyData();
        property.setName(name);
        OntologyData data = base().properties(List.of(property)).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("je vlastnost bez názvu");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" "})
    void relationshipWithoutName_isRejected(String name) {
        OntologyData data = base().relationships(List.of(relationship(name, "A", "B"))).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("je vztah bez názvu");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" "})
    void relationshipWithoutDomain_isRejected(String domain) {
        OntologyData data = base().relationships(List.of(relationship("r", domain, "B"))).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Vztah „r“")
                .hasMessageContaining("ze kterého vede");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" "})
    void relationshipWithoutRange_isRejected(String range) {
        OntologyData data = base().relationships(List.of(relationship("r", "A", range))).build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("do kterého vede");
    }

    @Test
    void propertyWithUnknownDomain_saysClassIsMissing() {
        OntologyData data = base()
                .classes(List.of(cls("A")))
                .properties(List.of(property("p", "Neznámý")))
                .build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of()))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Vlastnost „p“")
                .hasMessageContaining("pojmu „Neznámý“, který na listu „Subjekty a objekty práva“ není.");
    }

    @Test
    void relationshipFromClassWithInvalidType_namesTheType() {
        OntologyData data = base()
                .classes(List.of(cls("B")))
                .relationships(List.of(relationship("r", "A", "B")))
                .build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of("A", "Jiný")))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Vztah „r“ (list „Vztahy“) vede z pojmu „A“")
                .hasMessageContaining("neplatný typ „Jiný“");
    }

    @Test
    void relationshipFromClassWithEmptyType_asksToFillType() {
        OntologyData data = base()
                .classes(List.of(cls("B")))
                .relationships(List.of(relationship("r", "A", "B")))
                .build();

        assertThatThrownBy(() -> validator.validateOntologyData(data, Map.of("A", "")))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("nemá na listu „Subjekty a objekty práva“ vyplněný typ");
    }

    @Test
    void consistentData_passes_andPropertiesWithoutDomainAreAllowed() {
        OntologyData data = base()
                .classes(List.of(cls("A"), cls("B")))
                .properties(List.of(property("p", "A"), property("q", null), property("s", "")))
                .relationships(List.of(relationship("r", "A", "B")))
                .build();

        assertThatCode(() -> validator.validateOntologyData(data, Map.of())).doesNotThrowAnyException();
    }

    private static OntologyData.Builder base() {
        VocabularyMetadata metadata = new VocabularyMetadata();
        metadata.setName("Slovník");
        return OntologyData.builder().vocabularyMetadata(metadata);
    }

    private static ClassData cls(String name) {
        ClassData cls = new ClassData();
        cls.setName(name);
        return cls;
    }

    private static PropertyData property(String name, String domain) {
        PropertyData property = new PropertyData();
        property.setName(name);
        property.setDomain(domain);
        return property;
    }

    private static RelationshipData relationship(String name, String domain, String range) {
        RelationshipData relationship = new RelationshipData();
        relationship.setName(name);
        relationship.setDomain(domain);
        relationship.setRange(range);
        return relationship;
    }
}
