package com.dia.reader;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.reader.excel.ExcelReader;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Header columns are matched to mapping keys exactly, or by a header that contains the key. A header
 * shorter than the key must not match: the class sheet's "Typ" column ("Objekt práva") used to be
 * read as "Typ obsahu údaje" too, which the converter then reported as a dropped value.
 */
class ExcelReaderColumnMatchTest {

    private static final List<String> CLASS_HEADER = List.of(
            "Název", "Typ", "Popis", "Definice", "Zdroj", "Související zdroj", "Nadřazený pojem",
            "Alternativní název", "Ekvivalentní pojem", "Identifikátor", "Agenda (kód)",
            "Agendový informační systém (kód)");

    @Test
    void classSheetWithoutContentTypeColumn_typeIsNotReadAsContentType() throws Exception {
        ClassData place = readSingleClass(CLASS_HEADER,
                List.of("místo výkonu práce", "Objekt práva", "Adresa místa výkonu práce"));

        assertThat(place.getType()).isEqualTo("Objekt práva");
        assertThat(place.getContentType()).isNull();
    }

    @Test
    void classSheetWithContentTypeColumn_bothColumnsAreReadFromTheirOwnCells() throws Exception {
        List<String> header = new java.util.ArrayList<>(CLASS_HEADER);
        header.add("Typ obsahu údaje");
        List<String> row = new java.util.ArrayList<>(List.of("místo výkonu práce", "Objekt práva", "Adresa"));
        while (row.size() < CLASS_HEADER.size()) {
            row.add("");
        }
        row.add("evidenční");

        ClassData place = readSingleClass(header, row);

        assertThat(place.getType()).isEqualTo("Objekt práva");
        assertThat(place.getContentType()).isEqualTo("evidenční");
    }

    private static ClassData readSingleClass(List<String> header, List<String> values) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet vocabulary = workbook.createSheet("Slovník");
            fill(vocabulary.createRow(0), List.of("Název slovníku:", "Testovací slovník"));
            fill(vocabulary.createRow(1), List.of("Popis slovníku:", "Popis"));

            Sheet classes = workbook.createSheet("Subjekty a objekty práva");
            fill(classes.createRow(0), header);
            fill(classes.createRow(1), values);

            fill(workbook.createSheet("Vlastnosti").createRow(0),
                    List.of("Název", "Subjekt nebo objekt práva", "Popis", "Definice"));
            fill(workbook.createSheet("Vztahy").createRow(0),
                    List.of("Subjekt nebo objekt práva", "Název", "Subjekt nebo objekt práva", "Popis", "Definice"));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            OntologyData data = new ExcelReader().readOntologyFromExcel(new ByteArrayInputStream(out.toByteArray()));
            assertThat(data.getClasses()).hasSize(1);
            return data.getClasses().get(0);
        }
    }

    private static void fill(Row row, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            row.createCell(i).setCellValue(values.get(i));
        }
    }
}
