package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.VocabularyMetadata;
import com.dia.conversion.reader.excel.mapper.ColumnMapping;
import com.dia.conversion.reader.excel.mapper.ColumnMappingRegistry;
import com.dia.exception.ExcelReadingException;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.dia.conversion.reader.excel.poi.SheetTestSupport.fill;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VocabularySheetProcessorBranchTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet = workbook.createSheet("Slovník");

    @AfterEach
    void close() throws Exception {
        workbook.close();
    }

    @Test
    void keyValuePairs_mapped_unknownAndIncompleteRowsIgnored() throws Exception {
        ColumnMappingRegistry registry = new ColumnMappingRegistry();
        registry.registerMapping("Slovník", ColumnMapping.<VocabularyMetadata>builder()
                .withKeyValuePair("Název slovníku:", VocabularyMetadata::setName)
                .withKeyValuePair("Popis slovníku:", VocabularyMetadata::setDescription)
                .build());

        fill(sheet, 0, List.of("Název slovníku:", "Můj slovník"));
        fill(sheet, 1, List.of("Popis slovníku:"));                  // value cell absent
        sheet.getRow(1).createCell(1).setCellValue("   ");          // ...then blank value
        fill(sheet, 2, List.of("Neznámé pole:", "hodnota"));        // unknown key with value
        fill(sheet, 3, List.of("Jiné pole:"));                       // unknown key, no value cell
        sheet.getRow(3).createCell(1).setBlank();
        fill(sheet, 4, List.of("", "osiřelá hodnota"));             // value without key cell
        sheet.createRow(7).createCell(0).setCellValue("");          // empty key next to a value
        sheet.getRow(7).createCell(1).setCellValue("hodnota bez klíče");
        fill(sheet, 5, List.of("jen klíč"));                         // only key cell
        // row 6 missing -> empty

        VocabularyMetadata metadata = new VocabularySheetProcessor(registry).process(sheet);

        assertThat(metadata.getName()).isEqualTo("Můj slovník");
        assertThat(metadata.getDescription()).isNull();
    }

    @Test
    void missingMapping_isReported() {
        VocabularySheetProcessor processor = new VocabularySheetProcessor(new ColumnMappingRegistry());

        assertThatThrownBy(() -> processor.process(sheet))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Mapping for vocabulary sheet Slovník not found");
    }
}
