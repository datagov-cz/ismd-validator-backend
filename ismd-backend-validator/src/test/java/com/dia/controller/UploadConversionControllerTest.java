package com.dia.controller;

import com.dia.conversion.data.TransformationResult;
import com.dia.service.ValidationService;
import com.dia.validation.data.ISMDValidationReport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The tool's upload conversion on real fixtures, with the validator's own error gate switched on. Validation is
 * stubbed to report an ERROR where the gate needs one, so the tests do not depend on which rules are enabled.
 */
@SpringBootTest(properties = "validation.rules.enable-ontology-violation-download=false")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class UploadConversionControllerTest {

    private static final String FIXTURES = "com/dia/canonical/complete/";
    private static final String UPLOAD = "/api/converter/upload-conversion";

    @Autowired
    private MockMvc mockMvc;

    @MockitoSpyBean
    private ValidationService validationService;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void excelTheGateRefuses_isConvertedForUpload_withoutValidation() throws Exception {
        MockMultipartFile file = fixture("testExcelProject_no-lkod.xlsx", null);
        // An ERROR whatever rules are switched on, so the gate on /convert refuses the file.
        doReturn(ISMDValidationReport.error("pravidlo selhalo")).when(validationService)
                .validate(any(TransformationResult.class));

        JsonNode gated = json.readTree(mockMvc.perform(multipart("/api/converter/convert").file(file)
                        .param("output", "ttl").param("includeDetailedReport", "false"))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
        assertEquals("VALIDATION_REPORT_HAS_ERRORS", gated.get("errorCode").asText());

        org.mockito.Mockito.clearInvocations(validationService);
        JsonNode body = json.readTree(mockMvc.perform(multipart(UPLOAD).file(file))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertTrueTurtleWithConcepts(body.at("/data/output").asText());
        assertTrue(body.at("/data/validationResults").isMissingNode() || body.at("/data/validationResults").isNull());
        verifyNoInteractions(validationService);
    }

    @Test
    void archiAndEa_areConvertedForUpload() throws Exception {
        for (MockMultipartFile file : new MockMultipartFile[]{
                fixture("testArchiInput_no-lkod.xml", "application/xml"),
                fixture("testEAInput_no-lkod.xml", "application/xml")}) {
            JsonNode body = json.readTree(mockMvc.perform(multipart(UPLOAD).file(file))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertTrueTurtleWithConcepts(body.at("/data/output").asText());
        }
        verifyNoInteractions(validationService);
    }

    @Test
    void turtle_isNotSomethingToConvert() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "slovnik.ttl", "text/turtle", "<a> <b> <c> .".getBytes());

        JsonNode body = json.readTree(mockMvc.perform(multipart(UPLOAD).file(file))
                .andExpect(status().isUnsupportedMediaType()).andReturn().getResponse().getContentAsString());

        assertEquals("UNSUPPORTED_FORMAT", body.get("errorCode").asText());
        assertEquals(UploadConversionController.UNSUPPORTED_INPUT_MESSAGE, body.get("message").asText());
    }

    @Test
    void aUrlInsteadOfAFile_isNotFetched() throws Exception {
        JsonNode body = json.readTree(mockMvc.perform(multipart(UPLOAD).param("fileUrl", "http://169.254.169.254/"))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());

        assertEquals("UPLOAD_FILE_MISSING", body.get("errorCode").asText());
    }

    @Test
    void anUnconvertibleFile_isRefusedWithTheReason() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "x.xlsx", null, "not a zip".getBytes());

        JsonNode body = json.readTree(mockMvc.perform(multipart(UPLOAD).file(file))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());

        assertFalse(body.get("success").asBoolean());
        assertEquals("EXCEL_READ_FAILED", body.get("errorCode").asText());
        assertTrue(body.get("message").asText().startsWith("Soubor není platný sešit Excel"));
    }

    private static void assertTrueTurtleWithConcepts(String turtle) {
        Model model = ModelFactory.createDefaultModel();
        RDFParser.fromString(turtle, Lang.TURTLE).parse(model);
        assertTrue(model.contains(null, org.apache.jena.vocabulary.RDF.type, model.createResource(
                com.dia.constants.VocabularyConstants.OFN_NAMESPACE + com.dia.constants.VocabularyConstants.POJEM)),
                "output has concepts");
    }

    private static MockMultipartFile fixture(String name, String contentType) throws IOException {
        try (InputStream in = new ClassPathResource(FIXTURES + name).getInputStream()) {
            return new MockMultipartFile("file", name, contentType, in.readAllBytes());
        }
    }
}
