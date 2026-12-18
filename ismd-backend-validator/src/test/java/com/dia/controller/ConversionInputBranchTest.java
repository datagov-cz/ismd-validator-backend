package com.dia.controller;

import com.dia.controller.data.UrlMultipartFile;
import com.dia.enums.FileFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockMultipartHttpServletRequest;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ConversionInputBranchTest {

    private static UrlMultipartFile file(String content, String name, String type) {
        return new UrlMultipartFile(content.getBytes(StandardCharsets.UTF_8), name, type);
    }

    @Test
    void nonMultipartRequest_countsAsSingleFile() {
        assertThat(ConversionInput.isSingleFile(new MockHttpServletRequest())).isTrue();
    }

    @Test
    void multipartRequest_withOneOrTwoFiles() {
        MockMultipartHttpServletRequest one = new MockMultipartHttpServletRequest();
        one.addFile(new MockMultipartFile("file", "a.ttl", "text/turtle", new byte[]{1}));
        assertThat(ConversionInput.isSingleFile(one)).isTrue();

        MockMultipartHttpServletRequest two = new MockMultipartHttpServletRequest();
        two.addFile(new MockMultipartFile("file", "a.ttl", "text/turtle", new byte[]{1}));
        two.addFile(new MockMultipartFile("other", "b.ttl", "text/turtle", new byte[]{1}));
        assertThat(ConversionInput.isSingleFile(two)).isFalse();

        assertThat(ConversionInput.isSingleFile(new MockMultipartHttpServletRequest())).as("no file at all").isTrue();
    }

    @Test
    void noFilename_andNonTurtleType_isUnsupportedNotAnException() throws Exception {
        assertThat(ConversionInput.formatOf(file("plain bytes", null, "application/octet-stream")))
                .isEqualTo(FileFormat.UNSUPPORTED);
        assertThat(ConversionInput.formatOf(file("plain bytes", null, null)))
                .isEqualTo(FileFormat.UNSUPPORTED);
    }

    @Test
    void turtleByMediaType_withoutFilename() throws Exception {
        assertThat(ConversionInput.formatOf(file("<a> <b> <c> .", null, "text/turtle")))
                .isEqualTo(FileFormat.TURTLE);
    }

    @ParameterizedTest
    @CsvSource({
            "a.xlsx, application/octet-stream, XLSX",
            "A.XLSX, , XLSX",
            "vocabulary.ttl, , TURTLE",
            "vocabulary.ttl, application/octet-stream, TURTLE",
            "notes.txt, text/plain, UNSUPPORTED",
            "noextension, , UNSUPPORTED"
    })
    void formatByNameAndType(String name, String type, FileFormat expected) throws Exception {
        assertThat(ConversionInput.formatOf(file("content", name, type))).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/xml", "text/xml", "application/vnd.archimate+xml"})
    void archiHeaderWithoutVersion_isArchi(String type) throws Exception {
        String xml = "<?xml version=\"1.0\"?><model xmlns=\"http://www.opengroup.org/xsd/archimate\"/>";
        assertThat(ConversionInput.formatOf(file(xml, "model.xml", type))).isEqualTo(FileFormat.ARCHI_XML);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<root xmlns:xmi=\"http://schema.omg.org/spec/XMI/2.1\"/>",
            "<root xmi:version=\"2.1\"/>",
            "<root xmi:version=\"2.0\"/>",
            "<uml:Model><xmi:XMI/></uml:Model>",
            "<xmi:XMI>"})
    void everyXmiMarker_isXmi(String xml) throws Exception {
        assertThat(ConversionInput.formatOf(file(xml, "model.xml", "application/xml"))).isEqualTo(FileFormat.XMI);
    }

    @Test
    void emptyXmlFile_isNotRecognised() throws Exception {
        assertThat(ConversionInput.formatOf(file("", "model.xml", "application/xml"))).isEqualTo(FileFormat.UNSUPPORTED);
    }

    @Test
    void xmlWithoutModelHeader_ttlName_fallsBackToTurtleByName() throws Exception {
        assertThat(ConversionInput.formatOf(file("<root/>", "odd.ttl", "application/xml"))).isEqualTo(FileFormat.TURTLE);
    }
}
