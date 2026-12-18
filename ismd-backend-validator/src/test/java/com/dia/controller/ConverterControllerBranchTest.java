package com.dia.controller;

import com.dia.controller.dto.SeverityGroupDto;
import com.dia.controller.dto.ValidationResultsDto;
import com.dia.conversion.data.ConversionResult;
import com.dia.conversion.data.TransformationResult;
import com.dia.enums.FileFormat;
import com.dia.service.ConverterService;
import com.dia.service.DetailedValidationReportService;
import com.dia.service.UrlFileDownloader;
import com.dia.service.ValidationReportService;
import com.dia.service.ValidationService;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.data.DetailedValidationReportDto;
import com.dia.validation.data.ISMDValidationReport;
import com.dia.validation.data.OntologyInfoDto;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request paths of {@link ConverterController} not covered by {@link ConverterControllerIntegrationTest}. */
@WebMvcTest(ConverterController.class)
class ConverterControllerBranchTest {

    private static final byte[] ARCHI = ("<?xml version=\"1.0\"?><model xmlns=\"http://www.opengroup.org/xsd/archimate/3.0/\"/>")
            .getBytes(StandardCharsets.UTF_8);
    private static final byte[] XMI = ("<?xml version=\"1.0\"?><xmi:XMI xmi:version=\"2.1\"/>")
            .getBytes(StandardCharsets.UTF_8);
    private static final byte[] TTL = "<https://example.org/a> a <https://example.org/B> .".getBytes(StandardCharsets.UTF_8);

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
    private UrlFileDownloader urlFileDownloader;
    @MockitoBean
    private ValidationConfiguration validationConfiguration;

    private ConversionResult conversionResult;

    @BeforeEach
    void setUp() throws Exception {
        conversionResult = mock(ConversionResult.class);
        TransformationResult transformation = new TransformationResult(null, ModelFactory.createDefaultModel(), List.of(), "slovnik", "https://slovník.gov.cz/a/");
        when(conversionResult.getTransformationResult()).thenReturn(transformation);
        when(converterService.processArchiFile(anyString())).thenReturn(conversionResult);
        when(converterService.processEAFile(any())).thenReturn(conversionResult);
        when(converterService.processSSPOntology(anyString())).thenReturn(conversionResult);
        when(converterService.exportToJson(any(), any())).thenReturn("{\"out\":1}");
        when(converterService.exportToTurtle(any(), any())).thenReturn("@prefix ex: <https://example.org/> .");

        ISMDValidationReport report = ISMDValidationReport.empty();
        when(validationService.validate(any(TransformationResult.class))).thenReturn(report);
        when(validationService.validateTtlFile(any(MultipartFile.class))).thenReturn(report);
        when(validationReportService.convertToDto(any())).thenReturn(new ValidationResultsDto(List.of()));
        DetailedValidationReportDto detailed = new DetailedValidationReportDto(
                new OntologyInfoDto(Map.of("cs", "Slovník"), Map.of()), Map.of());
        when(detailedValidationReportService.generateDetailedReport(any(), any(Model.class))).thenReturn(detailed);
        when(detailedValidationReportService.generateDetailedReportFromTtlFile(any(), any())).thenReturn(detailed);
    }

    @Test
    void fileAndFileUrlTogether_isAmbiguous400() throws Exception {
        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "a.ttl", "text/turtle", TTL))
                        .param("fileUrl", "https://data.gov.cz/a.ttl"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("UPLOAD_SOURCE_AMBIGUOUS"));
        verifyNoInteractions(urlFileDownloader, converterService);
    }

    @Test
    void archi_withoutDetailedReport_skipsReportGeneration() throws Exception {
        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "model.xml", "application/xml", ARCHI))
                        .param("includeDetailedReport", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.output").value("{\"out\":1}"))
                .andExpect(jsonPath("$.data.validationReport").doesNotExist());
        verify(converterService).processArchiFile(anyString());
        verify(detailedValidationReportService, never()).generateDetailedReport(any(), any());
    }

    @Test
    void xmi_withoutDetailedReport_skipsReportGeneration() throws Exception {
        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "model.xmi", "application/xml", XMI))
                        .param("includeDetailedReport", "false")
                        .param("output", "ttl"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.output").value("@prefix ex: <https://example.org/> ."))
                .andExpect(jsonPath("$.data.validationReport").doesNotExist());
        verify(converterService).processEAFile(any());
        verify(detailedValidationReportService, never()).generateDetailedReport(any(), any());
    }

    @Test
    void turtle_withAndWithoutDetailedReport() throws Exception {
        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "v.ttl", "text/turtle", TTL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.output").doesNotExist())
                .andExpect(jsonPath("$.data.validationReport.ontology.name.cs").value("Slovník"));

        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "v.ttl", "text/turtle", TTL))
                        .param("includeDetailedReport", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.validationReport").doesNotExist());
        verify(detailedValidationReportService).generateDetailedReportFromTtlFile(any(), any());
    }

    @Test
    void detailedReportFailure_degradesToNoReport() throws Exception {
        when(detailedValidationReportService.generateDetailedReportFromTtlFile(any(), any()))
                .thenThrow(new IllegalStateException("broken"));

        mockMvc.perform(multipart("/api/converter/convert")
                        .file(new MockMultipartFile("file", "v.ttl", "text/turtle", TTL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.validationReport").doesNotExist());
    }

    @Test
    void ssp_convertsByIri_withAndWithoutDetailedReport() throws Exception {
        mockMvc.perform(post("/api/converter/ssp/convert").param("iri", "https://slovník.gov.cz/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.output").value("{\"out\":1}"))
                .andExpect(jsonPath("$.data.validationReport.ontology.name.cs").value("Slovník"));
        verify(converterService).exportToJson(eq(FileFormat.SSP), any());

        mockMvc.perform(post("/api/converter/ssp/convert")
                        .param("iri", "https://slovník.gov.cz/a")
                        .param("includeDetailedReport", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.validationReport").doesNotExist());
        verify(detailedValidationReportService).generateDetailedReport(any(), any());
    }

    @Test
    void ssp_emptyIri_isInvalidArgument() throws Exception {
        mockMvc.perform(post("/api/converter/ssp/convert").param("iri", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ARGUMENT"))
                .andExpect(jsonPath("$.message").value("Nebylo vloženo IRI slovníku určeného k převodu."));
        verify(converterService, never()).processSSPOntology(anyString());
    }

    @Test
    void ontologyDownloadEnabled_returnsOntologyData_evenWithValidationErrors() throws Exception {
        when(validationConfiguration.isEnableOntologyViolationDownload()).thenReturn(true);
        when(validationReportService.convertToDto(any())).thenReturn(new ValidationResultsDto(List.of(
                new SeverityGroupDto(ValidationSeverity.ERROR.getDisplayName(), 1, "chyba"))));

        mockMvc.perform(post("/api/converter/ssp/convert").param("iri", "https://slovník.gov.cz/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.output").value("{\"out\":1}"))
                .andExpect(jsonPath("$.data.ontologyData").value("@prefix ex: <https://example.org/> ."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "text/html", "*/*"})
    void acceptHeaderWithoutKnownType_defaultsToJson(String accept) throws Exception {
        mockMvc.perform(post("/api/converter/ssp/convert")
                        .param("iri", "https://slovník.gov.cz/a")
                        .header("Accept", accept))
                .andExpect(status().isOk());
        verify(converterService).exportToJson(eq(FileFormat.SSP), any());
        verify(converterService, never()).exportToTurtle(any(), any());
    }

    @Test
    void csvWithoutDetailedReport_isInvalidArgument() throws Exception {
        mockMvc.perform(post("/api/converter/convert/detailed-report/csv")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ARGUMENT"));
        verifyNoInteractions(detailedValidationReportService);
    }

    @Test
    void sanitizeDownloadFilename_nullAndOverlong() {
        assertThat(ConverterController.sanitizeDownloadFilename(null)).isEqualTo("validation-report");
        assertThat(ConverterController.sanitizeDownloadFilename("...")).isEqualTo("validation-report");
        String longName = "a".repeat(150);
        assertThat(ConverterController.sanitizeDownloadFilename(longName)).isEqualTo("a".repeat(100));
        assertThat(ConverterController.sanitizeDownloadFilename("a".repeat(100))).hasSize(100);
    }
}
