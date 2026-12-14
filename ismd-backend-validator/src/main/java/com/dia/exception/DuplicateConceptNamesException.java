package com.dia.exception;

import com.dia.conversion.transformer.DuplicateConceptNames.Duplicate;
import lombok.Getter;

import java.util.List;
import java.util.stream.Collectors;

/** Several concepts of the converted vocabulary share a name: the whole conversion is refused. */
@Getter
public class DuplicateConceptNamesException extends ConversionException {

    private static final int NAMES_IN_MESSAGE = 5;

    private final List<Duplicate> duplicates;

    public DuplicateConceptNamesException(List<Duplicate> duplicates) {
        super(message(duplicates));
        this.duplicates = List.copyOf(duplicates);
    }

    private static String message(List<Duplicate> duplicates) {
        String names = duplicates.stream().limit(NAMES_IN_MESSAGE)
                .map(d -> "„" + d.name() + "“ (" + d.conceptIris().size() + "×)")
                .collect(Collectors.joining(", "));
        int rest = duplicates.size() - NAMES_IN_MESSAGE;
        String more = rest > 0 ? " a " + rest + (rest < 5 ? " další" : " dalších") : "";
        return "Slovník obsahuje více pojmů se stejným názvem: " + names + more
                + ". Každý pojem musí mít ve slovníku jedinečný název.";
    }
}
