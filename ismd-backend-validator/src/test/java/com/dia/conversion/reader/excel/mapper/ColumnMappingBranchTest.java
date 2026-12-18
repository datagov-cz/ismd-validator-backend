package com.dia.conversion.reader.excel.mapper;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ColumnMappingBranchTest {

    private final Map<String, String> target = new HashMap<>();

    private final ColumnMapping<Map<String, String>> mapping = ColumnMapping.<Map<String, String>>builder()
            .withColumn("Datový typ", (m, v) -> m.put("dataType", v))
            .withKeyValuePair("Název slovníku:", (m, v) -> m.put("name", v))
            .build();

    @Test
    void exactLookups() {
        mapping.getColumnMapping("Datový typ").setProperty(target, "xsd:string");
        mapping.getKeyValueMapping("Název slovníku:").setProperty(target, "Slovník");

        assertThat(target).containsEntry("dataType", "xsd:string").containsEntry("name", "Slovník");
        assertThat(mapping.getColumnMapping("Datový")).isNull();
        assertThat(mapping.getKeyValueMapping("Popis:")).isNull();
        assertThat(mapping.getColumnNames()).containsExactly("Datový typ");
        assertThat(mapping.getKeyNames()).containsExactly("Název slovníku:");
    }

    @Test
    void flexibleLookup_exactThenEitherSideContains() {
        assertThat(mapping.getColumnMappingFlexible("Datový typ")).isSameAs(mapping.getColumnMapping("Datový typ"));

        mapping.getColumnMappingFlexible("Datový typ (xsd)").setProperty(target, "longer header");
        assertThat(target).containsEntry("dataType", "longer header");

        mapping.getColumnMappingFlexible("Datový").setProperty(target, "shorter header");
        assertThat(target).containsEntry("dataType", "shorter header");

        assertThat(mapping.getColumnMappingFlexible("Popis")).isNull();
    }

    @Test
    void registry_returnsRegisteredMappingOrNull() {
        ColumnMappingRegistry registry = new ColumnMappingRegistry();
        registry.registerMapping("Vlastnosti", mapping);

        assertThat(registry.<Map<String, String>>getMapping("Vlastnosti")).isSameAs(mapping);
        assertThat(registry.<Object>getMapping("Vztahy")).isNull();
    }
}
