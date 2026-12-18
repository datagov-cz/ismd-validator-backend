package com.dia.conversion.reader.excel.poi;

import com.dia.exception.ExcelReadingException;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkbookProcessorBranchTest {

    private final WorkbookProcessor processor = new WorkbookProcessor();

    @Test
    void getSheet_returnsExistingSheet_andRejectsMissingOne() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("Slovník");

            assertThat(processor.hasSheet(workbook, "Slovník")).isTrue();
            assertThat(processor.hasSheet(workbook, "Vztahy")).isFalse();
            assertThat(processor.getSheet(workbook, "Slovník").getSheetName()).isEqualTo("Slovník");
            assertThatThrownBy(() -> processor.getSheet(workbook, "Vztahy"))
                    .isInstanceOf(ExcelReadingException.class)
                    .hasMessageContaining("neobsahuje list „Vztahy“");
        }
    }
}
