package com.dia.constants;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class TypeMappingsBranchTest {

    @ParameterizedTest
    @CsvSource({
            "typ subjektu,Subjekt práva",
            "' typ objektu ',Objekt práva",
            "typ vlastnosti,Vlastnost",
            "Neznámý typ,Neznámý typ"
    })
    void mapArchiType(String in, String expected) {
        assertThat(TypeMappings.mapArchiType(in)).isEqualTo(expected);
    }

    @Test
    void mapArchiTypeKeepsBlankInput() {
        assertThat(TypeMappings.mapArchiType(null)).isNull();
        assertThat(TypeMappings.mapArchiType("  ")).isEqualTo("  ");
    }

    @ParameterizedTest
    @CsvSource({
            "' typ vlastnosti ',true",
            "Vlastnost,true",
            "datová vlastnost,true",
            "typ subjektu,false"
    })
    void isPropertyType(String in, boolean expected) {
        assertThat(TypeMappings.isPropertyType(in)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void isPropertyTypeBlank(String in) {
        assertThat(TypeMappings.isPropertyType(in)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "' ANO ',true", "yes,true", "True,true",
            "ne,false", "NO,false", "false,false"
    })
    void normalizeCzechBoolean(String in, boolean expected) {
        assertThat(TypeMappings.normalizeCzechBoolean(in)).isEqualTo(expected);
        assertThat(TypeMappings.isBooleanValue(in)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "možná", "1"})
    void normalizeCzechBooleanUnknown(String in) {
        assertThat(TypeMappings.normalizeCzechBoolean(in)).isNull();
        assertThat(TypeMappings.isBooleanValue(in)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "String,http://www.w3.org/2001/XMLSchema#string",
            "' boolean ',http://www.w3.org/2001/XMLSchema#boolean",
            "INTEGER,http://www.w3.org/2001/XMLSchema#integer",
            "date,http://www.w3.org/2001/XMLSchema#date",
            "custom,custom"
    })
    void mapToXsdType(String in, String expected) {
        assertThat(TypeMappings.mapToXSDType(in)).isEqualTo(expected);
    }

    @Test
    void mapToXsdTypeBlank() {
        assertThat(TypeMappings.mapToXSDType(null)).isNull();
        assertThat(TypeMappings.mapToXSDType(" ")).isEqualTo(" ");
    }
}
