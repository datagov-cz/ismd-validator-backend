package com.dia.controller;

import com.dia.controller.data.UrlMultipartFile;
import com.dia.enums.FileFormat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConversionInputTest {

    @ParameterizedTest
    @CsvSource({
            "text/turtle, TURTLE",
            "text/turtle; charset=UTF-8, TURTLE",
            "Text/Turtle;charset=utf-8, TURTLE",
            "text/html; charset=UTF-8, UNSUPPORTED",
            "text/turtle-star, UNSUPPORTED"
    })
    void turtleWithoutExtension_recognisedByMediaType(String contentType, FileFormat expected) throws Exception {
        byte[] content = "<https://example.org/a> a <https://example.org/B> .".getBytes();

        assertEquals(expected, ConversionInput.formatOf(new UrlMultipartFile(content, "sparql", contentType)));
    }
}
