package com.dia.controller;

import com.dia.controller.dto.ApiResponseDto;
import com.dia.controller.dto.ConversionResponseDto;
import com.dia.controller.dto.SeverityGroupDto;
import com.dia.controller.dto.ValidationResultsDto;
import com.dia.conversion.data.ConversionResult;
import com.dia.conversion.data.TransformationResult;
import com.dia.enums.ErrorCode;
import com.dia.enums.FileFormat;
import com.dia.exception.JsonExportException;
import com.dia.ofn.ConformanceIssue;
import com.dia.service.*;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.data.DetailedValidationReportDto;
import com.dia.validation.data.ISMDValidationReport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jena.ontology.OntModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test for {@link ConverterController}.
 *
 * @see ConverterController
 */
@WebMvcTest(ConverterController.class)
class ConverterControllerIntegrationTest {

    private static final String JSON_OUTPUT = "{\"result\":\"success\"}";
    private static final String TTL_OUTPUT = "@prefix : <http://example.org/> .\n:subject :predicate :object .";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ConverterService converterService;

    @MockitoBean
    private ValidationService validationService;

    @MockitoBean
    private ValidationReportService validationReportService;

    @MockitoBean
    private DetailedValidationReportService detailedValidationReportService;

    @MockitoBean
    private com.dia.service.UrlFileDownloader urlFileDownloader;


    @MockitoBean
    private com.dia.validation.config.ValidationConfiguration validationConfiguration;

    private String minimalArchiXML;
    private ObjectMapper objectMapper;
    private ConversionResult mockConversionResult;

    static Stream<Arguments> outputFormatProvider() {
        return Stream.of(
                Arguments.of("json", JSON_OUTPUT),
                Arguments.of("ttl", TTL_OUTPUT)
        );
    }

    private static final String UNSUPPORTED_INPUT = "Nepodporovaný formát souboru. Nahrajte sešit Excel (.xlsx), "
            + "export z Archi (.xml), export z Enterprise Architect (.xml, .xmi) nebo slovník v Turtle (.ttl). "
            + "Soubor XML musí být export modelu, ne jiný dokument XML.";

    static Stream<Arguments> fileValidationProvider() {
        return Stream.of(
                Arguments.of("Empty file",
                        new MockMultipartFile("file", "empty.xml", "application/xml", new byte[0]),
                        400, ErrorCode.UPLOAD_FILE_MISSING, "Nebyl vložen žádný soubor."),
                Arguments.of("Oversized file",
                        new MockMultipartFile("file", "large.xml", "application/xml", new byte[5_242_881]),
                        415, ErrorCode.UNSUPPORTED_FORMAT, UNSUPPORTED_INPUT), // Springboot has global file size limit that throws 415
                Arguments.of("Unsupported format",
                        new MockMultipartFile("file", "test.pdf", "application/pdf", "PDF content".getBytes()),
                        415, ErrorCode.UNSUPPORTED_FORMAT, UNSUPPORTED_INPUT)
        );
    }

    static Stream<Arguments> acceptHeaderProvider() {
        return Stream.of(
                Arguments.of("application/json", "json"),
                Arguments.of("text/turtle", "ttl"),
                Arguments.of("application/x-turtle", "ttl")
        );
    }

    static Stream<Arguments> fileFormatProvider() {
        String turtleContent = "@prefix : <http://example.org/> .\n:subject :predicate :object .";
        String genericXml = "<?xml version=\"1.0\"?>\n<root><element>content</element></root>";
        String xlsxContent = "fake xlsx content";

        return Stream.of(
                Arguments.of("Turtle file", "test.ttl", "text/turtle", turtleContent, false, 200),
                Arguments.of("Generic XML", "generic.xml", "application/xml", genericXml, false, 415),
                Arguments.of("XLSX file", "test.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxContent, true, 200)
        );
    }

    static Stream<Arguments> filenameEdgeCaseProvider() {
        return Stream.of(
                Arguments.of("Null filename", null),
                Arguments.of("Empty filename", "")
        );
    }

    static Stream<Arguments> multipleFilesProvider() {
        String content = "test content";
        return Stream.of(
                Arguments.of("Same parameter name",
                        new MockMultipartFile[]{
                                new MockMultipartFile("file", "test1.xml", "application/xml", content.getBytes()),
                                new MockMultipartFile("file", "test2.xml", "application/xml", content.getBytes())
                        }),
                Arguments.of("Different parameter names",
                        new MockMultipartFile[]{
                                new MockMultipartFile("file", "test1.xml", "application/xml", content.getBytes()),
                                new MockMultipartFile("file2", "test2.xml", "application/xml", content.getBytes())
                        })
        );
    }

    static Stream<Arguments> exportExceptionProvider() {
        return Stream.of(
                Arguments.of("json", "Error exporting to JSON"),
                Arguments.of("ttl", "Error exporting to Turtle")
        );
    }

    @BeforeEach
    void setup() throws IOException {
        this.objectMapper = new ObjectMapper();
        minimalArchiXML = loadTestFile();

        // Create a mock ConversionResult with a transformation result
        mockConversionResult = mock(ConversionResult.class);
        TransformationResult mockTransformationResult = mock(TransformationResult.class);
        OntModel mockOntModel = mock(OntModel.class);
        when(mockConversionResult.getTransformationResult()).thenReturn(mockTransformationResult);
        when(mockTransformationResult.getOntModel()).thenReturn(mockOntModel);

        // Create mock validation objects
        ISMDValidationReport mockValidationReport = mock(ISMDValidationReport.class);
        ValidationResultsDto mockValidationResults = mock(ValidationResultsDto.class);
        DetailedValidationReportDto mockDetailedReport = mock(DetailedValidationReportDto.class);

        // Configure validation service mocks
        when(validationService.validate(any(TransformationResult.class))).thenReturn(mockValidationReport);
        when(validationService.validateTtlFile(any(MultipartFile.class))).thenReturn(mockValidationReport);
        when(validationReportService.convertToDto(any(ISMDValidationReport.class))).thenReturn(mockValidationResults);
        when(detailedValidationReportService.generateDetailedReport(any(ISMDValidationReport.class), any(OntModel.class)))
                .thenReturn(mockDetailedReport);
        when(detailedValidationReportService.generateDetailedReportFromTtlFile(any(ISMDValidationReport.class), any(MultipartFile.class)))
                .thenReturn(mockDetailedReport);

        reset(converterService);
    }

    private ApiResponseDto<ConversionResponseDto> readBody(String responseBody) throws IOException {
        return objectMapper.readValue(responseBody, new TypeReference<>() {});
    }

    private String loadTestFile() throws IOException {
        ClassPathResource resource = new ClassPathResource("/com/dia/canonical/complete/testArchiInput_no-lkod.xml", getClass());
        return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    // ========== SUCCESSFUL CONVERSION TESTS ==========

    @ParameterizedTest(name = "Successful Archi XML conversion to {0}")
    @MethodSource("outputFormatProvider")
    void testSuccessfulArchiXmlConversion(String outputFormat, String expectedOutput) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        // Configure mock service behavior
        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        if ("json".equals(outputFormat)) {
            when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(expectedOutput);
        } else {
            when(converterService.exportToTurtle(eq(FileFormat.ARCHI_XML), any())).thenReturn(expectedOutput);
        }

        // Act & Assert
        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", outputFormat))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(expectedOutput, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        // Verify service interactions
        verify(converterService).processArchiFile(anyString());
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));

        if ("json".equals(outputFormat)) {
            verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        } else {
            verify(converterService).exportToTurtle(eq(FileFormat.ARCHI_XML), any());
        }
    }

    /** A fileUrl goes through the guarded downloader; its rejection is a 400, never an IO_ERROR. */
    @Test
    void fileUrl_rejectedByDownloader_400UrlRejected() throws Exception {
        when(urlFileDownloader.download("https://[::1]/slovnik.ttl"))
                .thenThrow(new com.dia.exception.UrlDownloadException("Soubor z uvedené URL nelze stáhnout."));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .param("fileUrl", "https://[::1]/slovnik.ttl"))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertTrue(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .contains("UPLOAD_URL_REJECTED"));
        verify(urlFileDownloader).download("https://[::1]/slovnik.ttl");
        verifyNoInteractions(converterService, validationService);
    }

    @Test
    void conversion_reportsConformanceIssues() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));
        ConformanceIssue issue = new ConformanceIssue(ConformanceIssue.Kind.CONCEPT_EXCLUDED,
                "https://slovník.gov.cz/test/pojem/věk", "pojmy[věk]", "pojem nesplňuje OFN schéma: definiční-obor");
        when(mockConversionResult.getTransformationResult().conformanceIssues()).thenReturn(List.of(issue));
        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file).param("output", "json"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode issues = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("conformanceIssues");
        assertEquals(1, issues.size());
        assertEquals("CONCEPT_EXCLUDED", issues.get(0).path("kind").asText());
        assertEquals("https://slovník.gov.cz/test/pojem/věk", issues.get(0).path("conceptIri").asText());
        assertEquals("pojmy[věk]", issues.get(0).path("location").asText());
    }

    @ParameterizedTest(name = "Successful XLSX conversion to {0}")
    @MethodSource("outputFormatProvider")
    void testSuccessfulXlsxConversion(String outputFormat, String expectedOutput) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "fake xlsx content".getBytes(StandardCharsets.UTF_8));

        // Configure mock service behavior
        when(converterService.processExcelFile(any(MultipartFile.class))).thenReturn(mockConversionResult);

        if ("json".equals(outputFormat)) {
            when(converterService.exportToJson(eq(FileFormat.XLSX), any())).thenReturn(expectedOutput);
        } else {
            when(converterService.exportToTurtle(eq(FileFormat.XLSX), any())).thenReturn(expectedOutput);
        }

        // Act & Assert
        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", outputFormat))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(expectedOutput, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        // Verify service interactions
        verify(converterService).processExcelFile(any(MultipartFile.class));
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));

        if ("json".equals(outputFormat)) {
            verify(converterService).exportToJson(eq(FileFormat.XLSX), any());
        } else {
            verify(converterService).exportToTurtle(eq(FileFormat.XLSX), any());
        }
    }

    @ParameterizedTest(name = "Successful XMI conversion to {0}")
    @MethodSource("outputFormatProvider")
    void testSuccessfulXmiConversion(String outputFormat, String expectedOutput) throws Exception {
        String xmiContent = "<?xml version=\"1.0\"?>\n<xmi:XMI xmi:version=\"2.0\"><test/></xmi:XMI>";
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xmi", "application/xml",
                xmiContent.getBytes(StandardCharsets.UTF_8));

        // Configure mock service behavior
        when(converterService.processEAFile(any(MultipartFile.class))).thenReturn(mockConversionResult);

        if ("json".equals(outputFormat)) {
            when(converterService.exportToJson(eq(FileFormat.XMI), any())).thenReturn(expectedOutput);
        } else {
            when(converterService.exportToTurtle(eq(FileFormat.XMI), any())).thenReturn(expectedOutput);
        }

        // Act & Assert
        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", outputFormat))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(expectedOutput, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        // Verify service interactions
        verify(converterService).processEAFile(any(MultipartFile.class));
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));

        if ("json".equals(outputFormat)) {
            verify(converterService).exportToJson(eq(FileFormat.XMI), any());
        } else {
            verify(converterService).exportToTurtle(eq(FileFormat.XMI), any());
        }
    }

    // ========== FILE VALIDATION TESTS ==========

    @ParameterizedTest(name = "File validation: {0}")
    @MethodSource("fileValidationProvider")
    void testFileValidation(String testName, MockMultipartFile file, int expectedStatus, ErrorCode expectedCode, String expectedMessage) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify error DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(expectedCode, body.getErrorCode());
        assertEquals(expectedMessage, body.getMessage());
    }

    // ========== ACCEPT HEADER TESTS ==========

    @ParameterizedTest(name = "Accept header: {0}")
    @MethodSource("acceptHeaderProvider")
    void testAcceptHeaderFormatDetection(String acceptHeader, String expectedServiceMethod) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        String expectedOutput;
        if ("json".equals(expectedServiceMethod)) {
            expectedOutput = JSON_OUTPUT;
            when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);
        } else {
            expectedOutput = TTL_OUTPUT;
            when(converterService.exportToTurtle(eq(FileFormat.ARCHI_XML), any())).thenReturn(TTL_OUTPUT);
        }

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .header("Accept", acceptHeader))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(expectedOutput, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));

        if ("json".equals(expectedServiceMethod)) {
            verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        } else {
            verify(converterService).exportToTurtle(eq(FileFormat.ARCHI_XML), any());
        }
    }

    // ========== OUTPUT FORMAT CASE TESTS ==========

    @ParameterizedTest(name = "Output format case: {0}")
    @ValueSource(strings = {"json", "JSON", "Json", "JsOn", "ttl", "TTL", "Ttl", "TtL"})
    void testOutputFormatCaseInsensitive(String outputFormat) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        boolean isJson = outputFormat.equalsIgnoreCase("json");
        String expectedOutput;
        if (isJson) {
            expectedOutput = JSON_OUTPUT;
            when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);
        } else {
            expectedOutput = TTL_OUTPUT;
            when(converterService.exportToTurtle(eq(FileFormat.ARCHI_XML), any())).thenReturn(TTL_OUTPUT);
        }

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", outputFormat))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(expectedOutput, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));

        if (isJson) {
            verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        } else {
            verify(converterService).exportToTurtle(eq(FileFormat.ARCHI_XML), any());
        }
    }

    // ========== XML CONTENT TYPE TESTS ==========

    @ParameterizedTest(name = "XML content type: {0}")
    @ValueSource(strings = {"application/xml", "text/xml", "application/xml+custom"})
    void testXmlContentTypeVariations(String contentType) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", contentType,
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(JSON_OUTPUT, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(converterService).processArchiFile(anyString());
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    // ========== FILE FORMAT DETECTION TESTS ==========

    @ParameterizedTest(name = "File format detection: {0}")
    @MethodSource("fileFormatProvider")
    void testFileFormatDetection(String testName, String filename, String contentType, String content,
                                 boolean shouldCallService, int expectedStatus) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, contentType,
                content.getBytes(StandardCharsets.UTF_8));

        if (shouldCallService && filename.endsWith(".xlsx")) {
            when(converterService.processExcelFile(any(MultipartFile.class))).thenReturn(mockConversionResult);
            when(converterService.exportToJson(eq(FileFormat.XLSX), any())).thenReturn(JSON_OUTPUT);
        } else if (shouldCallService) {
            when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
            when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);
        }

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType("application/json"))
                .andReturn();

        if (expectedStatus == 200) {
            // Parse and verify success DTO response
            String responseBody = result.getResponse().getContentAsString();
            ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
            ConversionResponseDto responseDto = body.getData();

            assertNotNull(responseDto);
            if (filename.endsWith(".ttl")) {
                assertNull(responseDto.getOutput()); // Turtle files don't produce conversion output
                assertNotNull(responseDto.getValidationResults()); // Turtle files have validation
            } else {
                assertEquals(JSON_OUTPUT, responseDto.getOutput());
                assertNotNull(responseDto.getValidationResults());
            }
            assertTrue(body.isSuccess());
        } else {
            // Parse and verify error DTO response
            String responseBody = result.getResponse().getContentAsString();
            ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
            ConversionResponseDto responseDto = body.getData();

            assertFalse(body.isSuccess());
            assertNull(responseDto);
            assertEquals(ErrorCode.UNSUPPORTED_FORMAT, body.getErrorCode());
        }

        if (shouldCallService && filename.endsWith(".xlsx")) {
            verify(converterService).processExcelFile(any(MultipartFile.class));
            verify(validationService).validate(any(TransformationResult.class));
            verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
        } else if (shouldCallService && !filename.endsWith(".ttl")) {
            verify(converterService).processArchiFile(anyString());
            verify(validationService).validate(any(TransformationResult.class));
            verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
        } else {
            verifyNoInteractions(converterService);
            if (!filename.endsWith(".ttl")) {
                verifyNoInteractions(validationService);
                verifyNoInteractions(validationReportService);
            }
        }
    }

    // ========== FILENAME EDGE CASES ==========

    @ParameterizedTest(name = "Filename edge case: {0}")
    @MethodSource("filenameEdgeCaseProvider")
    void testFilenameEdgeCases(String testName, String filename) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(JSON_OUTPUT, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    // ========== MULTIPLE FILES TESTS ==========

    @ParameterizedTest(name = "Multiple files: {0}")
    @MethodSource("multipleFilesProvider")
    void testMultipleFileRejection(String testName, MockMultipartFile[] files) throws Exception {
        var request = multipart("/api/converter/convert");
        for (MockMultipartFile file : files) {
            request.file(file);
        }

        MvcResult result = mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify error DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.UPLOAD_MULTIPLE_FILES, body.getErrorCode());
        assertEquals("Můžete nahrát pouze jeden soubor.", body.getMessage());
    }

    // ========== EXCEPTION HANDLING TESTS ==========

    @ParameterizedTest(name = "Export exception: {0}")
    @MethodSource("exportExceptionProvider")
    void testExportExceptions(String outputFormat, String exceptionMessage) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        if ("json".equals(outputFormat)) {
            when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any()))
                    .thenThrow(new JsonExportException(exceptionMessage));
        } else {
            when(converterService.exportToTurtle(eq(FileFormat.ARCHI_XML), any()))
                    .thenThrow(new JsonExportException(exceptionMessage));
        }

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", outputFormat))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify error DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.EXPORT_FAILED, body.getErrorCode());
        assertEquals(exceptionMessage, body.getMessage());

        // Validation services should still be called before export
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    @Test
    void testUnsupportedOutputFormat() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", "csv"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify error DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.UNSUPPORTED_FORMAT, body.getErrorCode());
        assertEquals("Nepodporovaný výstupní formát: csv", body.getMessage());

        // Validation services should still be called before export attempt
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    // ========== INDIVIDUAL NON-PARAMETERIZABLE TESTS ==========

    @Test
    void testServiceExceptionHandling() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString()))
                .thenThrow(new RuntimeException("Service processing error"));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify error DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.INTERNAL_ERROR, body.getErrorCode());
        assertEquals(ErrorCode.INTERNAL_ERROR.getDefaultMessage(), body.getMessage());

        // Validation services should not be called if processing fails
        verifyNoInteractions(validationService);
        verifyNoInteractions(validationReportService);
    }

    @Test
    void testValidationErrorsWithholdOutputButReturnResults() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        ValidationResultsDto resultsWithErrors = new ValidationResultsDto(List.of(
                new SeverityGroupDto(ValidationSeverity.ERROR.getDisplayName(), 1, "chyba")));
        when(validationReportService.convertToDto(any(ISMDValidationReport.class))).thenReturn(resultsWithErrors);
        when(mockConversionResult.getTransformationResult().conformanceIssues()).thenReturn(List.of(
                new ConformanceIssue(ConformanceIssue.Kind.VOCABULARY_INVALID, null, "", "required property 'název' not found")));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isBadRequest())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertFalse(body.get("success").asBoolean());
        assertEquals(ErrorCode.VALIDATION_REPORT_HAS_ERRORS.name(), body.get("errorCode").asText());
        assertEquals(1, body.at("/data/validationResults/severityGroups").size());
        assertTrue(body.at("/data/output").isNull());
        assertEquals("VOCABULARY_INVALID", body.at("/data/conformanceIssues/0/kind").asText());
        verify(converterService, never()).exportToJson(any(), any());
    }

    @Test
    void duplicateConceptNames_rejectWholeRequest400_withEveryDuplicate() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml", minimalArchiXML.getBytes(StandardCharsets.UTF_8));
        when(converterService.processArchiFile(anyString())).thenThrow(new com.dia.exception.DuplicateConceptNamesException(
                List.of(new com.dia.conversion.transformer.DuplicateConceptNames.Duplicate("Řidič", "cs",
                        List.of("https://slovník.gov.cz/x/pojem/řidič", "https://slovník.gov.cz/x/pojem/řidič-2")))));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isBadRequest())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertFalse(body.get("success").asBoolean());
        assertEquals(ErrorCode.VOCABULARY_DUPLICATE_CONCEPT_NAMES.name(), body.get("errorCode").asText());
        assertEquals("Slovník obsahuje více pojmů se stejným názvem: „Řidič“ (2×). Každý pojem musí mít ve slovníku "
                + "jedinečný název.", body.get("message").asText());
        assertEquals("Řidič", body.at("/data/duplicates/0/name").asText());
        assertEquals(2, body.at("/data/duplicates/0/conceptIris").size());
        verify(converterService, never()).exportToTurtle(any(), any());
    }

    @Test
    void vocabularyNotOfn_isRejected400_withEveryVocabularyIssue() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml", minimalArchiXML.getBytes(StandardCharsets.UTF_8));
        when(converterService.processArchiFile(anyString())).thenThrow(new com.dia.exception.OfnConformanceException(
                "https://slovník.gov.cz/x", List.of(new ConformanceIssue(ConformanceIssue.Kind.VOCABULARY_INVALID,
                        null, "/iri", "does not match the iri pattern"))));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isBadRequest())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertFalse(body.get("success").asBoolean());
        assertEquals(ErrorCode.VOCABULARY_OFN_NONCONFORMANT.name(), body.get("errorCode").asText());
        assertEquals("https://slovník.gov.cz/x", body.at("/data/vocabularyIri").asText());
        assertEquals("VOCABULARY_INVALID", body.at("/data/issues/0/kind").asText());
        assertEquals("/iri", body.at("/data/issues/0/location").asText());
    }

    @Test
    void testDefaultOutputFormat() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(JSON_OUTPUT, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    @Test
    void testOutputParameterOverridesAcceptHeader() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", "json")
                        .header("Accept", "text/turtle"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(JSON_OUTPUT, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    @Test
    void testEmptyOutputParameter() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);
        when(converterService.exportToJson(eq(FileFormat.ARCHI_XML), any())).thenReturn(JSON_OUTPUT);

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert")
                        .file(file)
                        .param("output", ""))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify DTO response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertNotNull(responseDto);
        assertEquals(JSON_OUTPUT, responseDto.getOutput());
        assertTrue(body.isSuccess());
        assertNotNull(responseDto.getValidationResults());

        verify(converterService).exportToJson(eq(FileFormat.ARCHI_XML), any());
        verify(validationService).validate(any(TransformationResult.class));
        verify(validationReportService).convertToDto(any(ISMDValidationReport.class));
    }

    @Test
    void testEmptyMultipartRequest() throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/converter/convert"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.UPLOAD_FILE_MISSING, body.getErrorCode());
        assertEquals("Nebyl vložen žádný soubor.", body.getMessage());
    }

    @Test
    void testValidationServiceException() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.xml", "application/xml",
                minimalArchiXML.getBytes(StandardCharsets.UTF_8));

        when(converterService.processArchiFile(anyString())).thenReturn(mockConversionResult);

        // Mock the validation service to throw exception
        when(validationService.validate(any(TransformationResult.class)))
                .thenThrow(new RuntimeException("Validation service error"));

        MvcResult result = mockMvc.perform(multipart("/api/converter/convert").file(file))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType("application/json"))
                .andReturn();

        // Parse and verify response
        String responseBody = result.getResponse().getContentAsString();
        ApiResponseDto<ConversionResponseDto> body = readBody(responseBody);
        ConversionResponseDto responseDto = body.getData();

        assertFalse(body.isSuccess());
        assertNull(responseDto);
        assertEquals(ErrorCode.INTERNAL_ERROR, body.getErrorCode());
        assertEquals(ErrorCode.INTERNAL_ERROR.getDefaultMessage(), body.getMessage());

        verify(converterService).processArchiFile(anyString());
        verify(validationService).validate(any(TransformationResult.class));
        verifyNoInteractions(validationReportService);
    }

    @Test
    void detailedReportCsv_isUtf8AttachmentWithBomAndSafeFilename() throws Exception {
        when(detailedValidationReportService.generateCSV(any())).thenReturn("Concept_IRI\nžluťoučký\n");
        String body = "{\"detailedReport\":{\"ontology\":{\"name\":{},\"description\":{}},\"validation\":{}}}";

        MvcResult result = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/converter/convert/detailed-report/csv")
                        .param("filename", "../Příliš \"zlý\"\r\nX-Evil: 1")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();

        String disposition = result.getResponse().getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.startsWith("attachment;"), disposition);
        assertTrue(disposition.contains("filename*=UTF-8''"), disposition);
        assertFalse(disposition.contains("\r") || disposition.contains("\n") || disposition.contains("/"), disposition);
        assertTrue(java.net.URLDecoder.decode(disposition, StandardCharsets.UTF_8).contains("Příliš"), disposition);

        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, java.util.Arrays.copyOf(bytes, 3));
        assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("žluťoučký"));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "report, report",
            "'', validation-report",
            "../../etc/passwd, _.._etc_passwd",
            "slovník-2026, slovník-2026"
    })
    void sanitizeDownloadFilename(String raw, String expected) {
        assertEquals(expected, ConverterController.sanitizeDownloadFilename(raw));
    }
}
