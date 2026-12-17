package com.dia.conversion.data;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OntologyDataBuilderTest {

    @Test
    void nullLists_becomeEmpty() {
        OntologyData data = OntologyData.builder()
                .classes(null).properties(null).relationships(null).hierarchies(null)
                .build();

        assertThat(data.getClasses()).isEmpty();
        assertThat(data.getProperties()).isEmpty();
        assertThat(data.getRelationships()).isEmpty();
        assertThat(data.getHierarchies()).isEmpty();
        assertThat(data.getVocabularyMetadata()).isNull();
    }

    @Test
    void lists_areCopied_andUnmodifiable() {
        List<ClassData> classes = new ArrayList<>(List.of(new ClassData()));
        OntologyData data = OntologyData.builder().classes(classes).build();

        classes.add(new ClassData());

        assertThat(data.getClasses()).hasSize(1);
        assertThatThrownBy(() -> data.getClasses().add(new ClassData()))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
