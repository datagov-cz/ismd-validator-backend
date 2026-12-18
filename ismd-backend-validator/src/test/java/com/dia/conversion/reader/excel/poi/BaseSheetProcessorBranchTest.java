package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.reader.excel.mapper.ColumnMappingRegistry;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Shared helpers of {@link BaseSheetProcessor}, exercised through a minimal concrete subclass.
 */
class BaseSheetProcessorBranchTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet = workbook.createSheet("S");
    private final Probe probe = new Probe();

    @AfterEach
    void close() throws Exception {
        workbook.close();
    }

    @Test
    void cellValues_areRenderedPerType() {
        Row row = sheet.createRow(0);
        row.createCell(0).setCellValue("  text  ");
        row.createCell(1).setCellValue(42.0);
        row.createCell(2).setCellValue(2.5);
        row.createCell(3).setCellValue(true);
        row.createCell(4).setCellFormula("1+1");
        row.createCell(5).setBlank();
        row.createCell(6).setCellErrorValue(FormulaError.DIV0.getCode());

        assertThat(probe.getCellValueAsString(null)).isEmpty();
        assertThat(probe.getCellValueAsString(row.getCell(0))).isEqualTo("text");
        assertThat(probe.getCellValueAsString(row.getCell(1))).isEqualTo("42");
        assertThat(probe.getCellValueAsString(row.getCell(2))).isEqualTo("2.5");
        assertThat(probe.getCellValueAsString(row.getCell(3))).isEqualTo("true");
        assertThat(probe.getCellValueAsString(row.getCell(4))).isEqualTo("1+1");
        assertThat(probe.getCellValueAsString(row.getCell(5))).isEmpty();
        assertThat(probe.getCellValueAsString(row.getCell(6))).isEmpty();
    }

    @Test
    void dateFormattedCell_isRenderedAsDate() {
        CellStyle dateStyle = workbook.createCellStyle();
        dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd"));
        Cell cell = sheet.createRow(0).createCell(0);
        cell.setCellValue(LocalDateTime.of(2024, 1, 15, 0, 0));
        cell.setCellStyle(dateStyle);

        assertThat(probe.getCellValueAsString(cell)).isEqualTo(cell.getDateCellValue().toString())
                .contains("2024");
    }

    @Test
    void unreadableCell_isTreatedAsEmpty() {
        Cell broken = mock(Cell.class);
        when(broken.getCellType()).thenThrow(new IllegalStateException("corrupt"));

        assertThat(probe.getCellValueAsString(broken)).isEmpty();
    }

    @Test
    void rowEmptiness() {
        Row blankOnly = sheet.createRow(0);
        blankOnly.createCell(0).setCellValue("   ");
        blankOnly.createCell(1).setBlank();
        Row withValue = sheet.createRow(1);
        withValue.createCell(3).setCellValue("x");

        assertThat(probe.isRowEmpty(null)).isTrue();
        assertThat(probe.isRowEmpty(blankOnly)).isTrue();
        assertThat(probe.isRowEmpty(withValue)).isFalse();
    }

    @Test
    void columnIndexMap_skipsEmptyHeaders_andHandlesMissingRow() {
        Row header = sheet.createRow(0);
        header.createCell(0).setCellValue("Název");
        header.createCell(1).setCellValue("");
        header.createCell(2).setCellValue("Popis");

        assertThat(probe.createColumnIndexMap(header)).containsExactlyInAnyOrderEntriesOf(
                Map.of("Název", 0, "Popis", 2));
        assertThat(probe.createColumnIndexMap(null)).isEmpty();
    }

    @Test
    void findColumnIndex_exactThenShortestContainingHeader() {
        Map<String, Integer> columns = new HashMap<>();
        columns.put("Typ", 1);
        columns.put("Instance definovány číselníkem (IRI číselníku)", 7);
        columns.put("Instance definovány číselníkem (IRI)", 5);
        columns.put("Typ obsahu údaje", 9);

        assertThat(probe.findColumnIndex("Typ", columns)).isEqualTo(1);
        assertThat(probe.findColumnIndex("Instance definovány číselníkem", columns)).isEqualTo(5);
        // a header shorter than the key never matches
        assertThat(probe.findColumnIndex("Typ obsahu údaje a další", columns)).isNull();
        assertThat(probe.findColumnIndex("Neexistuje", columns)).isNull();
    }

    @Test
    void findColumnIndex_tiesOnLengthResolvedByLowestIndex() {
        Map<String, Integer> columns = new HashMap<>();
        columns.put("Zdroj B", 4);
        columns.put("Zdroj A", 2);

        assertThat(probe.findColumnIndex("Zdroj", columns)).isEqualTo(2);
    }

    @Test
    void unmappedColumns_andValueCounting() {
        Map<String, Integer> columns = new LinkedHashMap<>();
        columns.put("Název", 0);
        columns.put("Poznámka", 1);
        columns.put("Instance definovány číselníkem (IRI)", 2);
        Map<String, Integer> unmapped = probe.unmappedColumns(columns, Set.of("Název", "Instance definovány číselníkem"));
        assertThat(unmapped).containsExactly(Map.entry("Poznámka", 1));

        Row filled = sheet.createRow(1);
        filled.createCell(1).setCellValue("něco");
        Row empty = sheet.createRow(2);
        empty.createCell(0).setCellValue("jen název");

        Map<String, Integer> counts = new HashMap<>();
        probe.countUnmappedValues(filled, unmapped, counts);
        probe.countUnmappedValues(empty, unmapped, counts);
        probe.countUnmappedValues(filled, unmapped, counts);

        assertThat(counts).containsExactly(Map.entry("Poznámka", 2));
    }

    private static final class Probe extends BaseSheetProcessor<Void> {
        Probe() {
            super(new ColumnMappingRegistry());
        }

        @Override
        public Void process(Sheet sheet) {
            return null;
        }
    }
}
