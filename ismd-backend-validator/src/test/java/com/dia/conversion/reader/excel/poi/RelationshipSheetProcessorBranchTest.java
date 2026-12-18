package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.RelationshipData;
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

class RelationshipSheetProcessorBranchTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet = workbook.createSheet("Vztahy");
    private final RelationshipSheetProcessor processor;

    RelationshipSheetProcessorBranchTest() {
        ColumnMappingRegistry registry = new ColumnMappingRegistry();
        registry.registerMapping("Vztahy", ColumnMapping.<RelationshipData>builder()
                .withColumn("Název", RelationshipData::setName)
                .withColumn("Popis", RelationshipData::setDescription)
                .withColumn("Zdroj", RelationshipData::setSource)
                .build());
        processor = new RelationshipSheetProcessor(registry);
    }

    @AfterEach
    void close() throws Exception {
        workbook.close();
    }

    @Test
    void domainNameRangeReadByPosition_otherColumnsByHeader() throws Exception {
        sheet.createRow(0).createCell(0).setBlank();   // existing but empty row before the header
        fill(sheet, 1, List.of("Subjekt nebo objekt práva", "Název", "Subjekt nebo objekt práva (cíl)",
                "Popis", "Zdroj", "Neznámý sloupec"));
        fill(sheet, 2, List.of("Osoba", "vlastní", "Věc", "popis vztahu", "", "hodnota navíc"));
        // row 3 missing -> empty, skipped
        fill(sheet, 4, List.of("Osoba", "užívá", "Věc", "", "https://zdroj"));

        List<RelationshipData> relationships = processor.process(sheet);

        assertThat(relationships).hasSize(2);
        RelationshipData first = relationships.get(0);
        assertThat(first.getDomain()).isEqualTo("Osoba");
        assertThat(first.getName()).isEqualTo("vlastní");
        assertThat(first.getRange()).isEqualTo("Věc");
        assertThat(first.getDescription()).isEqualTo("popis vztahu");
        assertThat(first.getSource()).isNull();
        RelationshipData second = relationships.get(1);
        assertThat(second.getName()).isEqualTo("užívá");
        assertThat(second.getDescription()).isNull();
        assertThat(second.getSource()).isEqualTo("https://zdroj");
    }

    @Test
    void sheetWithoutHeader_isRejected() {
        fill(sheet, 0, List.of("Název", "Popis"));

        assertThatThrownBy(() -> processor.process(sheet))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("List „Vztahy“ nemá řádek se záhlavím");
    }
}
