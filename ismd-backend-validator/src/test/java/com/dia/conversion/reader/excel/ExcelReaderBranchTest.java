package com.dia.conversion.reader.excel;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.HierarchyData;
import com.dia.conversion.data.OntologyData;
import com.dia.exception.ExcelReadingException;
import com.dia.exception.MissingVocabularyNameException;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Branches of {@link ExcelReader}: missing sheets, class-type filtering, hierarchy extraction,
 * identifier validation and the last-modified timestamp. Workbooks are built in memory.
 */
class ExcelReaderBranchTest {

    private static final List<String> CLASS_HEADER = List.of(
            "Název", "Typ", "Popis", "Definice", "Nadřazený pojem", "Identifikátor");
    private static final List<String> PROPERTY_HEADER = List.of(
            "Název", "Subjekt nebo objekt práva", "Popis", "Definice", "Nadřazený pojem", "Identifikátor");
    private static final List<String> RELATIONSHIP_HEADER = List.of(
            "Subjekt nebo objekt práva", "Název", "Subjekt nebo objekt práva", "Popis", "Identifikátor");

    private final ExcelReader reader = new ExcelReader();

    // ---------------------------------------------------------------- opening and sheets

    @Test
    void notAnXlsx_isRejectedWithFriendlyMessage() {
        InputStream garbage = new ByteArrayInputStream("this is not a workbook".getBytes());

        assertThatThrownBy(() -> reader.readOntologyFromExcel(garbage))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("není platný sešit Excel");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Slovník", "Subjekty a objekty práva", "Vlastnosti", "Vztahy"})
    void missingSheet_isReportedByName(String missing) throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.omit = missing;

        assertThatThrownBy(() -> read(spec))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("neobsahuje list „" + missing + "“");
    }

    @Test
    void missingVocabularyName_propagatesConversionException() {
        WorkbookSpec spec = new WorkbookSpec();
        spec.vocabularyName = null;

        assertThatThrownBy(() -> read(spec))
                .isInstanceOf(MissingVocabularyNameException.class)
                .hasMessageContaining("Název slovníku");
    }

    // ---------------------------------------------------------------- class types

    @Test
    void classesWithEmptyOrInvalidType_areDropped_validOnesKept() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Osoba", "  Subjekt práva  ", "popis", "def"));
        spec.classes.add(List.of("Věc", "Objekt práva"));
        spec.classes.add(List.of("Bez typu", "", "popis"));
        spec.classes.add(List.of("Špatný typ", "Něco jiného", "popis"));

        OntologyData data = read(spec);

        assertThat(data.getClasses()).extracting(ClassData::getName).containsExactly("Osoba", "Věc");
    }

    @Test
    void noValidClasses_yieldsEmptyClassList() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Bez typu", "", "popis"));

        OntologyData data = read(spec);

        assertThat(data.getClasses()).isEmpty();
    }

    @Test
    void propertyOfClassWithEmptyType_explainsMissingType() {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Bez typu", "", "popis"));
        spec.properties.add(List.of("jméno", "Bez typu", "popis"));

        assertThatThrownBy(() -> read(spec))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Vlastnost „jméno“")
                .hasMessageContaining("nemá na listu „Subjekty a objekty práva“ vyplněný typ");
    }

    @Test
    void propertyOfClassWithInvalidType_namesTheInvalidType() {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Špatný", " Subjekt ", "popis"));
        spec.properties.add(List.of("jméno", "Špatný", "popis"));

        assertThatThrownBy(() -> read(spec))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("neplatný typ „Subjekt“");
    }

    // ---------------------------------------------------------------- hierarchies

    @Test
    void classAndPropertyHierarchies_areExtracted() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Osoba", "Subjekt práva", "popis osoby"));
        spec.classes.add(List.of("Fyzická osoba", "Subjekt práva", "popis FO", "", "  Osoba  "));
        spec.properties.add(List.of("jméno", "Osoba", "popis jména"));
        spec.properties.add(List.of("křestní jméno", "Osoba", "popis křestního", "", "jméno"));

        OntologyData data = read(spec);

        assertThat(data.getHierarchies()).hasSize(2);
        HierarchyData classHier = data.getHierarchies().get(0);
        assertThat(classHier.getSubClass()).isEqualTo("Fyzická osoba");
        assertThat(classHier.getSuperClass()).isEqualTo("Osoba");
        assertThat(classHier.getRelationshipId()).isEqualTo("CLASS-HIER-Fyzická osoba");
        assertThat(classHier.getRelationshipName()).isEqualTo("IS-A relationship");
        assertThat(classHier.getDescription()).isEqualTo("popis FO");

        HierarchyData propHier = data.getHierarchies().get(1);
        assertThat(propHier.getSubClass()).isEqualTo("křestní jméno");
        assertThat(propHier.getSuperClass()).isEqualTo("jméno");
        assertThat(propHier.getRelationshipId()).isEqualTo("PROP-HIER-křestní jméno");
        assertThat(propHier.getRelationshipName()).isEqualTo("subPropertyOf relationship");
        assertThat(propHier.getDescription()).isEqualTo("popis křestního");
    }

    @Test
    void templateExternalAndSelfReferencingParents_produceNoHierarchy() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Subjekt", "Subjekt práva", "", "", "Osoba"));
        spec.classes.add(List.of("Objekt", "Objekt práva", "", "", "Věc"));
        spec.classes.add(List.of("A", "Subjekt práva", "", "", "Subjekt"));
        spec.classes.add(List.of("B", "Objekt práva", "", "", "Objekt"));
        spec.classes.add(List.of("C", "Objekt práva", "", "", "http://example.org/C"));
        spec.classes.add(List.of("D", "Objekt práva", "", "", "https://example.org/D"));
        spec.classes.add(List.of("E", "Objekt práva", "", "", "E"));
        spec.properties.add(List.of("Vlastnost", "A", "", "", "x"));
        spec.properties.add(List.of("p", "A", "", "", "Vlastnost"));

        OntologyData data = read(spec);

        assertThat(data.getClasses()).hasSize(7);
        assertThat(data.getProperties()).hasSize(2);
        assertThat(data.getHierarchies()).isEmpty();
    }

    @Test
    void namelessPropertyWithParent_isRejectedNotTurnedIntoHierarchy() {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Osoba", "Subjekt práva"));
        spec.properties.add(List.of("", "Osoba", "popis", "", "jméno"));

        assertThatThrownBy(() -> read(spec))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("je vlastnost bez názvu");
    }

    // ---------------------------------------------------------------- identifiers

    @Test
    void identifiers_keptOnlyWhenValidIri() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.classes.add(List.of("Osoba", "Subjekt práva", "", "", "", "https://example.org/osoba"));
        spec.classes.add(List.of("Věc", "Objekt práva", "", "", "", "not an iri"));
        spec.properties.add(List.of("jméno", "Osoba", "", "", "", "https://example.org/jmeno"));
        spec.properties.add(List.of("příjmení", "Osoba", "", "", "", "bad id"));
        spec.relationships.add(List.of("Osoba", "vlastní", "Věc", "", "https://example.org/vlastni"));
        spec.relationships.add(List.of("Osoba", "užívá", "Věc", "", "nope"));

        OntologyData data = read(spec);

        assertThat(data.getClasses().get(0).getIdentifier()).isEqualTo("https://example.org/osoba");
        assertThat(data.getClasses().get(1).getIdentifier()).isNull();
        assertThat(data.getProperties().get(0).getIdentifier()).isEqualTo("https://example.org/jmeno");
        assertThat(data.getProperties().get(1).getIdentifier()).isNull();
        assertThat(data.getRelationships().get(0).getIdentifier()).isEqualTo("https://example.org/vlastni");
        assertThat(data.getRelationships().get(1).getIdentifier()).isNull();
        assertThat(data.getRelationships().get(0).getDomain()).isEqualTo("Osoba");
        assertThat(data.getRelationships().get(0).getRange()).isEqualTo("Věc");
    }

    // ---------------------------------------------------------------- last modified

    @Test
    void modifiedCoreProperty_becomesDateOfModification() throws Exception {
        WorkbookSpec spec = new WorkbookSpec();
        spec.modified = Date.from(Instant.parse("2024-03-05T10:15:30Z"));

        OntologyData data = read(spec);

        assertThat(data.getVocabularyMetadata().getDateOfModification()).isEqualTo("2024-03-05T11:15:30+01:00");
        assertThat(data.getVocabularyMetadata().getName()).isEqualTo("Testovací slovník");
        assertThat(data.getVocabularyMetadata().getDescription()).isEqualTo("Popis");
    }

    // ---------------------------------------------------------------- helpers

    private OntologyData read(WorkbookSpec spec) throws Exception {
        return reader.readOntologyFromExcel(new ByteArrayInputStream(spec.toBytes()));
    }

    private static final class WorkbookSpec {
        String omit;
        String vocabularyName = "Testovací slovník";
        Date modified;
        final List<List<String>> classes = new ArrayList<>();
        final List<List<String>> properties = new ArrayList<>();
        final List<List<String>> relationships = new ArrayList<>();

        byte[] toBytes() throws IOException {
            try (XSSFWorkbook workbook = new XSSFWorkbook()) {
                if (!"Slovník".equals(omit)) {
                    Sheet vocabulary = workbook.createSheet("Slovník");
                    fill(vocabulary.createRow(0), vocabularyName == null
                            ? List.of("Název slovníku:", "")
                            : List.of("Název slovníku:", vocabularyName));
                    fill(vocabulary.createRow(1), List.of("Popis slovníku:", "Popis"));
                }
                if (!"Subjekty a objekty práva".equals(omit)) {
                    sheet(workbook, "Subjekty a objekty práva", CLASS_HEADER, classes);
                }
                if (!"Vlastnosti".equals(omit)) {
                    sheet(workbook, "Vlastnosti", PROPERTY_HEADER, properties);
                }
                if (!"Vztahy".equals(omit)) {
                    sheet(workbook, "Vztahy", RELATIONSHIP_HEADER, relationships);
                }
                if (modified != null) {
                    workbook.getProperties().getCoreProperties().setModified(Optional.of(modified));
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                workbook.write(out);
                return out.toByteArray();
            }
        }

        private static void sheet(XSSFWorkbook workbook, String name, List<String> header, List<List<String>> rows) {
            Sheet sheet = workbook.createSheet(name);
            fill(sheet.createRow(0), header);
            for (int i = 0; i < rows.size(); i++) {
                fill(sheet.createRow(i + 1), rows.get(i));
            }
        }

        private static void fill(Row row, List<String> values) {
            for (int i = 0; i < values.size(); i++) {
                row.createCell(i).setCellValue(values.get(i));
            }
        }
    }
}
