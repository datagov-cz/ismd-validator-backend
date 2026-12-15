package com.dia.controller.dto;

import java.util.List;

/**
 * Body of {@code VOCABULARY_DUPLICATE_CONCEPT_NAMES}: every shared name with the concepts using it.
 *
 * @param duplicates each name used by more than one concept
 */
public record DuplicateConceptNamesDto(List<Duplicate> duplicates) {

    /**
     * @param name        the name as first written in the file
     * @param language    its language tag, empty when it has none
     * @param conceptIris the concepts using it
     */
    public record Duplicate(String name, String language, List<String> conceptIris) {
    }
}
