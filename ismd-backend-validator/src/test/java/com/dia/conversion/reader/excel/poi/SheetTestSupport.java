package com.dia.conversion.reader.excel.poi;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

import java.util.List;

/** Fills POI rows from string lists; empty strings leave the cell absent. */
final class SheetTestSupport {

    private SheetTestSupport() {
    }

    static Row fill(Sheet sheet, int rowIndex, List<String> values) {
        Row row = sheet.createRow(rowIndex);
        for (int i = 0; i < values.size(); i++) {
            if (!values.get(i).isEmpty()) {
                row.createCell(i).setCellValue(values.get(i));
            }
        }
        return row;
    }
}
