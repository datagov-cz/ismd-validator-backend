package com.dia.conversion.data;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class HierarchyDataTest {

    @ParameterizedTest
    @CsvSource(value = {
            "Pod, Nad, true",
            "NULL, Nad, false",
            "'  ', Nad, false",
            "Pod, NULL, false",
            "Pod, '  ', false",
    }, nullValues = "NULL")
    void hasValidData_needsBothNonBlankSides(String sub, String sup, boolean valid) {
        assertThat(new HierarchyData(sub, sup, "id", "je").hasValidData()).isEqualTo(valid);
    }
}
