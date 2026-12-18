package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.ClassData;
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

class ClassSheetProcessorBranchTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet = workbook.createSheet("Subjekty a objekty práva");
    private final ClassSheetProcessor processor;

    ClassSheetProcessorBranchTest() {
        ColumnMappingRegistry registry = new ColumnMappingRegistry();
        registry.registerMapping("Subjekty a objekty práva", ColumnMapping.<ClassData>builder()
                .withColumn("Název", ClassData::setName)
                .withColumn("Typ", ClassData::setType)
                .withColumn("Popis", ClassData::setDescription)
                .withColumn("Definice", ClassData::setDefinition)
                .withColumn("Zdroj", ClassData::setSource)
                .build());
        processor = new ClassSheetProcessor(registry);
    }

    @AfterEach
    void close() throws Exception {
        workbook.close();
    }

    @Test
    void headerFoundBelowPreambleRows_dataRowsMapped_emptyAndNamelessRowsSkipped() throws Exception {
        fill(sheet, 0, List.of("Šablona slovníku"));
        sheet.createRow(1).createCell(0).setBlank();   // existing but empty row before the header
        fill(sheet, 2, List.of("Název", "Typ", "Popis", "Definice", "Poznámka"));
        fill(sheet, 3, List.of("Osoba", "Subjekt práva", "popis", "def", "ignorováno"));
        // row 4 missing -> empty
        fill(sheet, 5, List.of("", "Objekt práva", "bez názvu"));
        fill(sheet, 6, List.of("Věc", "Objekt práva"));

        List<ClassData> classes = processor.process(sheet);

        assertThat(classes).extracting(ClassData::getName).containsExactly("Osoba", "Věc");
        ClassData osoba = classes.get(0);
        assertThat(osoba.getType()).isEqualTo("Subjekt práva");
        assertThat(osoba.getDescription()).isEqualTo("popis");
        assertThat(osoba.getDefinition()).isEqualTo("def");
        assertThat(osoba.getSource()).isNull();
        assertThat(classes.get(1).getDescription()).isNull();
    }

    @Test
    void sheetWithoutHeader_isRejected() {
        fill(sheet, 0, List.of("Název", "Typ"));

        assertThatThrownBy(() -> processor.process(sheet))
                .isInstanceOf(ExcelReadingException.class)
                .hasMessageContaining("Subjekty a objekty práva")
                .hasMessageContaining("záhlavím");
    }
}
