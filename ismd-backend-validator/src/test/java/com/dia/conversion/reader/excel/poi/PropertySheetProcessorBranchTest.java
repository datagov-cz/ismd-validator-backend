package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.PropertyData;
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

class PropertySheetProcessorBranchTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet = workbook.createSheet("Vlastnosti");
    private final PropertySheetProcessor processor;

    PropertySheetProcessorBranchTest() {
        ColumnMappingRegistry registry = new ColumnMappingRegistry();
        registry.registerMapping("Vlastnosti", ColumnMapping.<PropertyData>builder()
                .withColumn("Název", PropertyData::setName)
                .withColumn("Subjekt nebo objekt práva", PropertyData::setDomain)
                .withColumn("Popis", PropertyData::setDescription)
                .withColumn("Datový typ", PropertyData::setDataType)
                .withColumn("Zdroj", PropertyData::setSource)
                .build());
        processor = new PropertySheetProcessor(registry);
    }

    @AfterEach
    void close() throws Exception {
        workbook.close();
    }

    @Test
    void headerFoundBelowPreamble_rowsMapped_emptyRowsSkipped() throws Exception {
        sheet.createRow(0).createCell(0).setCellValue("  ");   // existing but empty row before the header
        fill(sheet, 1, List.of("Název", "Subjekt nebo objekt práva", "Popis", "Datový typ (xsd)", "Extra"));
        fill(sheet, 2, List.of("jméno", "Osoba", "popis", "xsd:string", "x"));
        fill(sheet, 3, List.of(" ", " "));
        fill(sheet, 4, List.of("věk", "Osoba", "", "", ""));

        List<PropertyData> properties = processor.process(sheet);

        assertThat(properties).extracting(PropertyData::getName).containsExactly("jméno", "věk");
        assertThat(properties.get(0).getDomain()).isEqualTo("Osoba");
        assertThat(properties.get(0).getDataType()).isEqualTo("xsd:string");
        assertThat(properties.get(0).getSource()).isNull();
        assertThat(properties.get(1).getDescription()).isNull();
    }

    @Test
    void sheetWithoutHeader_isRejected() {
        fill(sheet, 0, List.of("Název", "Popis"));

        assertThatThrownBy(() -> processor.process(sheet))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("List „Vlastnosti“ nemá řádek se záhlavím");
    }
}
