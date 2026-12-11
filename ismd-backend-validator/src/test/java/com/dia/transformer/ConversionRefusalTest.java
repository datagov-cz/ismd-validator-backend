package com.dia.transformer;

import com.dia.conversion.engine.ConverterEngine;
import com.dia.exception.DuplicateConceptNamesException;
import com.dia.exception.ExcelReadingException;
import com.dia.exception.FileParsingException;
import com.dia.exception.MissingVocabularyNameException;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Files the converter refuses, made by changing one thing in the golden fixtures: the whole request fails with a
 * reason the user can act on.
 */
@SpringBootTest
@ActiveProfiles("test")
class ConversionRefusalTest {

    private static final String FIXTURES = "com/dia/canonical/complete/";
    private static final String EXCEL = "testExcelProject_no-lkod.xlsx";
    private static final String ARCHI = "testArchiInput_no-lkod.xml";

    @Autowired
    private ConverterEngine engine;

    @Test
    void excel_relationshipNamedLikeAProperty_refusesTheWholeFile() throws Exception {
        MockMultipartFile file = excel(workbook -> cell(workbook, "Vztahy", 2, "Název",
                "Jméno držitele řidičského průkazu"));

        DuplicateConceptNamesException thrown =
                assertThrows(DuplicateConceptNamesException.class, () -> engine.processExcelFile(file));

        assertEquals(1, thrown.getDuplicates().size());
        assertEquals("Jméno držitele řidičského průkazu", thrown.getDuplicates().get(0).name());
        assertEquals(2, thrown.getDuplicates().get(0).conceptIris().size());
        assertTrue(thrown.getMessage().startsWith(
                "Slovník obsahuje více pojmů se stejným názvem: „Jméno držitele řidičského průkazu“ (2×)."));
    }

    @Test
    void archi_twoClassesNamedTheSameUpToCase_refusesTheWholeFile() throws Exception {
        String archi = fixture(ARCHI);
        String renamed = archi.replace(">Vozidlo</name>", ">řidič </name>");
        assertTrue(!renamed.equals(archi), "fixture still names a class Vozidlo");

        DuplicateConceptNamesException thrown =
                assertThrows(DuplicateConceptNamesException.class, () -> engine.processArchiFile(renamed));

        assertEquals(1, thrown.getDuplicates().size());
        assertTrue("Řidič".equalsIgnoreCase(thrown.getDuplicates().get(0).name()), thrown.getMessage());
        assertEquals(2, thrown.getDuplicates().get(0).conceptIris().size());
    }

    @Test
    void excel_twoPropertiesNamedTheSameWithoutIdentifier_refusesInsteadOfDroppingOne() throws Exception {
        String name = "Rodné číslo držitele řidičského průkazu";
        MockMultipartFile file = excel(workbook -> {
            cell(workbook, "Vlastnosti", 3, "Název", name);
            cell(workbook, "Vlastnosti", 3, "Identifikátor", "");
        });

        DuplicateConceptNamesException thrown =
                assertThrows(DuplicateConceptNamesException.class, () -> engine.processExcelFile(file));

        assertEquals(1, thrown.getDuplicates().size());
        assertEquals(name, thrown.getDuplicates().get(0).name());
        assertEquals(2, thrown.getDuplicates().get(0).conceptIris().size());
    }

    @Test
    void excel_classWithoutAType_saysTheTypeIsMissing() throws Exception {
        MockMultipartFile file = excel(workbook -> cell(workbook, "Subjekty a objekty práva", 2, "Typ", ""));

        ExcelReadingException thrown = assertThrows(ExcelReadingException.class, () -> engine.processExcelFile(file));

        assertTrue(thrown.getMessage().contains("pojmu „Řidič“, který nemá na listu „Subjekty a objekty práva“ "
                + "vyplněný typ."), thrown.getMessage());
    }

    @Test
    void archi_withADoctype_isRefusedAsDoctypeNotAsDamage() throws Exception {
        String archi = fixture(ARCHI);
        int prologEnd = archi.indexOf("?>") + 2;
        String withDoctype = archi.substring(0, prologEnd) + "<!DOCTYPE x [<!ENTITY e \"e\">]>"
                + archi.substring(prologEnd);

        FileParsingException thrown = assertThrows(FileParsingException.class,
                () -> engine.processArchiFile(withDoctype));

        assertTrue(thrown.getMessage().startsWith("Soubor obsahuje deklaraci DOCTYPE"), thrown.getMessage());
    }

    @Test
    void excel_missingSheet_namesTheSheet() throws Exception {
        MockMultipartFile file = excel(workbook -> workbook.removeSheetAt(workbook.getSheetIndex("Vztahy")));

        ExcelReadingException thrown = assertThrows(ExcelReadingException.class, () -> engine.processExcelFile(file));

        assertEquals("Sešit neobsahuje list „Vztahy“. Použijte šablonu z metodiky popisu dat a názvy listů neměňte.",
                thrown.getMessage());
    }

    @Test
    void excel_noVocabularyName_isTheSameRefusalAsForArchi() throws Exception {
        MockMultipartFile file = excel(workbook -> workbook.getSheet("Slovník").getRow(0).getCell(1).setBlank());

        MissingVocabularyNameException thrown =
                assertThrows(MissingVocabularyNameException.class, () -> engine.processExcelFile(file));

        assertEquals("Slovník nemá vyplněný název (list „Slovník“, řádek „Název slovníku“).", thrown.getMessage());
    }

    @Test
    void excel_classWithAnUnknownType_isNamedWithItsType() throws Exception {
        MockMultipartFile file = excel(workbook -> cell(workbook, "Subjekty a objekty práva", 2, "Typ", "Něco jiného"));

        ExcelReadingException thrown = assertThrows(ExcelReadingException.class, () -> engine.processExcelFile(file));

        assertTrue(thrown.getMessage().contains("pojmu „Řidič“, který má na listu „Subjekty a objekty práva“ "
                + "neplatný typ „Něco jiného“. Povolený typ je „Subjekt práva“ nebo „Objekt práva“."), thrown.getMessage());
    }

    @Test
    void excel_propertyOfAMissingClass_namesBoth() throws Exception {
        MockMultipartFile file = excel(workbook -> cell(workbook, "Vlastnosti", 2, "Subjekt nebo objekt práva",
                "Neexistující třída"));

        ExcelReadingException thrown = assertThrows(ExcelReadingException.class, () -> engine.processExcelFile(file));

        assertEquals("Vlastnost „Jméno držitele řidičského průkazu“ (list „Vlastnosti“) patří k pojmu „Neexistující "
                + "třída“, který na listu „Subjekty a objekty práva“ není.", thrown.getMessage());
    }

    @Test
    void excel_notAWorkbook_saysSo() {
        MockMultipartFile file = new MockMultipartFile("file", "x.xlsx", null, "not a zip".getBytes());

        ExcelReadingException thrown = assertThrows(ExcelReadingException.class, () -> engine.processExcelFile(file));

        assertTrue(thrown.getMessage().startsWith("Soubor není platný sešit Excel (.xlsx)."), thrown.getMessage());
    }

    @Test
    void archi_truncatedFile_namesWhereTheXmlBreaks() throws Exception {
        String archi = fixture(ARCHI);

        FileParsingException thrown = assertThrows(FileParsingException.class,
                () -> engine.processArchiFile(archi.substring(0, archi.length() / 2)));

        assertTrue(thrown.getMessage().matches(
                "Soubor není platný XML dokument \\(chyba na řádku \\d+, ve sloupci \\d+\\)\\. .*Archi znovu\\."),
                thrown.getMessage());
    }

    /** Sets the cell in the given column of the first data row (0-based {@code row}) found under the header row. */
    private static void cell(Workbook workbook, String sheetName, int row, String column, String value) {
        Sheet sheet = workbook.getSheet(sheetName);
        Row header = sheet.getRow(1);
        for (int c = 0; c < header.getLastCellNum(); c++) {
            if (header.getCell(c) != null && column.equals(header.getCell(c).getStringCellValue().trim())) {
                sheet.getRow(row).getCell(c, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK).setCellValue(value);
                return;
            }
        }
        throw new IllegalArgumentException("No column " + column + " on " + sheetName);
    }

    private static MockMultipartFile excel(Consumer<Workbook> change) throws IOException {
        try (InputStream in = new ClassPathResource(FIXTURES + EXCEL).getInputStream();
             Workbook workbook = new XSSFWorkbook(in);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            change.accept(workbook);
            workbook.write(out);
            return new MockMultipartFile("file", "slovnik.xlsx", null, out.toByteArray());
        }
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = new ClassPathResource(FIXTURES + name).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
