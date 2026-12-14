package com.dia.controller;

import com.dia.config.GlobalExceptionHandler;
import com.dia.exception.ValidationRunException;
import com.dia.service.ConverterService;
import com.dia.service.DetailedValidationReportService;
import com.dia.service.UrlFileDownloader;
import com.dia.service.ValidationReportService;
import com.dia.service.ValidationService;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.sparql.SparqlEndpointUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Over HTTP, through {@link GlobalExceptionHandler}: a validation that could not run and an SSP that did not answer
 * get their own status and code, never a 200 report or a generic 400 / 500.
 */
class RunFailureStatusTest {

    private final ValidationService validationService = mock(ValidationService.class);
    private final ConverterService converterService = mock(ConverterService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ConverterController converter = new ConverterController(converterService, validationService,
                mock(ValidationReportService.class), mock(DetailedValidationReportService.class),
                new ValidationConfiguration(), mock(UrlFileDownloader.class));
        mvc = MockMvcBuilders.standaloneSetup(new ValidatorController(validationService), converter)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static final String BODY = "{\"ontologyContent\":\"<https://a/b> a <https://a/C> .\",\"iri\":\"https://a/\"}";

    @Test
    void validate_busy_is503() throws Exception {
        when(validationService.validateTtl(anyString())).thenThrow(ValidationRunException.busy(30_000));

        mvc.perform(post("/api/validator/validate").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_BUSY"));
    }

    @Test
    void validate_timedOut_is422() throws Exception {
        when(validationService.validateTtl(anyString())).thenThrow(ValidationRunException.timedOut(10_000));

        mvc.perform(post("/api/validator/validate").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_TIMEOUT"))
                .andExpect(jsonPath("$.message").value(
                        "Validace slovníku nedoběhla do 10 s. Slovník je pro validaci příliš rozsáhlý."));
    }

    @Test
    void validate_engineFailed_is500() throws Exception {
        when(validationService.validateTtl(anyString()))
                .thenThrow(ValidationRunException.failed(new IllegalStateException("x")));

        mvc.perform(post("/api/validator/validate").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ENGINE_FAILED"));
    }

    @Test
    void sspConvert_sspUnavailable_is503() throws Exception {
        when(converterService.processSSPOntology(anyString()))
                .thenThrow(new SparqlEndpointUnavailableException("SSP", "SSP concepts fetch failed: timeout"));

        mvc.perform(post("/api/converter/ssp/convert").param("iri", "https://slovník.gov.cz/agendový/a1/"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SPARQL_ENDPOINT_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value(
                        "SSP data nejsou momentálně dostupná, zkuste to prosím později."));
    }

    @Test
    void sspConvert_unsafeIri_is400() throws Exception {
        when(converterService.processSSPOntology(anyString()))
                .thenThrow(new IllegalArgumentException("IRI slovníku není platné http(s) IRI: urn:x"));

        mvc.perform(post("/api/converter/ssp/convert").param("iri", "urn:x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ARGUMENT"));
    }
}
