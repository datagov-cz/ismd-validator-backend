package com.dia.controller;

import com.dia.controller.dto.ConformanceIssueDto;
import com.dia.controller.dto.ApiResponseDto;
import com.dia.controller.dto.ConversionResponseDto;
import com.dia.controller.dto.DetailedReportCsvRequestDto;
import com.dia.controller.dto.ValidationResultsDto;
import com.dia.conversion.data.ConversionResult;
import com.dia.enums.ErrorCode;
import com.dia.enums.FileFormat;
import com.dia.exception.*;
import com.dia.service.*;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.data.DetailedValidationReportDto;
import com.dia.validation.data.ISMDValidationReport;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.ontology.OntModel;
import org.slf4j.MDC;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.dia.constants.FormatConstants.Converter.*;
import static com.dia.enums.FileFormat.*;

@RestController
@RequestMapping("/api/converter")
@RequiredArgsConstructor
@Slf4j
public class ConverterController {

    private final ConverterService converterService;
    private final ValidationService validationService;
    private final ValidationReportService validationReportService;
    private final DetailedValidationReportService detailedValidationReportService;
    private final com.dia.validation.config.ValidationConfiguration validationConfiguration;
    private final UrlFileDownloader urlFileDownloader;

    private static final String UNSUPPORTED_INPUT_MESSAGE = "Nepodporovaný formát souboru. Nahrajte sešit Excel "
            + "(.xlsx), export z Archi (.xml), export z Enterprise Architect (.xml, .xmi) nebo slovník v Turtle (.ttl). "
            + "Soubor XML musí být export modelu, ne jiný dokument XML.";

    @Operation(
            summary = "Konverze slovníku ze souboru nebo URL do formátu dle OFN a jeho export dle parametrů,",
            description = "Konverze slovníku ze souboru nebo URL do formátu dle OFN a jeho export dle parametrů. Podporuje vstup v Archi xml, EA xmi, Excel xlsx, a SSP. Podporuje vložení pouze jednoho souboru. Podporuje slovníky v url dle OFN. Formát výstupu konverze podporuje json-ld a ttl. Podporuje validaci dle SHACL. Podporuje generaci výpisu z validace."
    )
    @PostMapping("/convert")
    public ResponseEntity<ApiResponseDto<ConversionResponseDto>> convertFile(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "fileUrl", required = false) String fileUrl,
            @RequestParam(value = "output", required = false) String output,
            @RequestParam(value = "includeDetailedReport", required = false, defaultValue = "true") Boolean includeDetailedReport,
            @RequestHeader(value = "Accept", required = false) String acceptHeader,
            HttpServletRequest request
    ) throws Exception {
        String requestId = MDC.get(LOG_REQUEST_ID);

        String outputFormat = determineOutputFormat(output, acceptHeader);

        if (file != null) {
            log.info("File conversion requested: filename={}, size={}, outputFormat={}, include detailed report={}",
                    file.getOriginalFilename(), file.getSize(), output, includeDetailedReport);
        }

        if (fileUrl != null) {
            log.info("File conversion requested: fileUrl={}, outputFormat={}, include detailed report={}",
                    fileUrl, output, includeDetailedReport);
        }

        if (file != null && fileUrl != null) {
            throw new UploadRequestException(ErrorCode.UPLOAD_SOURCE_AMBIGUOUS);
        }

        if (!ConversionInput.isSingleFile(request)) {
            throw new UploadRequestException(ErrorCode.UPLOAD_MULTIPLE_FILES);
        }

        MultipartFile processedFile = file;

        if (fileUrl != null) {
            processedFile = urlFileDownloader.download(fileUrl);
        }

        if (processedFile == null || processedFile.isEmpty()) {
            log.warn("Empty file upload attempt");
            throw new UploadRequestException(ErrorCode.UPLOAD_FILE_MISSING);
        }

        FileFormat fileFormat = ConversionInput.formatOf(processedFile);
        if (fileFormat == UNSUPPORTED) {
            log.warn("Unsupported file type upload attempt");
            throw new UnsupportedFormatException(UNSUPPORTED_INPUT_MESSAGE);
        }

        log.info("File format determined: requestId={}, format={}", requestId, fileFormat);

        return switch (fileFormat) {
            case ARCHI_XML -> {
                log.debug("Processing Archi XML file: requestId={}", requestId);
                String xmlContent = new String(processedFile.getBytes(), StandardCharsets.UTF_8);
                ConversionResult conversionResult = converterService.processArchiFile(xmlContent);

                ISMDValidationReport report = validationService.validate(conversionResult.getTransformationResult());
                ValidationResultsDto results = convertReportToDto(report);
                DetailedValidationReportDto detailedReport = Boolean.TRUE.equals(includeDetailedReport) ?
                        generateDetailedValidationReport(report, conversionResult.getTransformationResult().getOntModel(), requestId) : null;

                ResponseEntity<ApiResponseDto<ConversionResponseDto>> response = getResponseEntity(
                        outputFormat, fileFormat, conversionResult, results, detailedReport
                );
                log.info("File successfully converted: requestId={}, inputFormat={}, outputFormat={}, validationResults={}, detailedReportIncluded={}",
                        requestId, fileFormat, output, results, includeDetailedReport);
                yield response;
            }
            case XMI -> {
                log.debug("Processing XMI file: requestId={}", requestId);
                ConversionResult conversionResult = converterService.processEAFile(processedFile);

                ISMDValidationReport report = validationService.validate(conversionResult.getTransformationResult());
                ValidationResultsDto results = convertReportToDto(report);
                DetailedValidationReportDto detailedReport = Boolean.TRUE.equals(includeDetailedReport) ?
                        generateDetailedValidationReport(report, conversionResult.getTransformationResult().getOntModel(), requestId) : null;

                ResponseEntity<ApiResponseDto<ConversionResponseDto>> response = getResponseEntity(
                        outputFormat, fileFormat, conversionResult, results, detailedReport
                );
                log.info("File successfully converted: requestId={}, inputFormat={}, outputFormat={}, validationResults={}, detailedReportIncluded={}",
                        requestId, fileFormat, output, results, includeDetailedReport);
                yield response;
            }
            case XLSX -> {
                log.debug("Processing XLSX file: requestId={}", requestId);
                ConversionResult conversionResult = converterService.processExcelFile(processedFile);

                ISMDValidationReport report = validationService.validate(conversionResult.getTransformationResult());
                ValidationResultsDto results = convertReportToDto(report);
                DetailedValidationReportDto detailedReport = Boolean.TRUE.equals(includeDetailedReport) ?
                        generateDetailedValidationReport(report, conversionResult.getTransformationResult().getOntModel(), requestId) : null;

                ResponseEntity<ApiResponseDto<ConversionResponseDto>> response = getResponseEntity(
                        outputFormat, fileFormat, conversionResult, results, detailedReport
                );
                log.info("File successfully converted: requestId={}, inputFormat={}, outputFormat={}, validationResults={}, detailedReportIncluded={}",
                        requestId, fileFormat, output, results, includeDetailedReport);
                yield response;
            }
            case TURTLE -> {
                log.debug("Processing TTL file: requestId={}", requestId);

                ISMDValidationReport report = validationService.validateTtlFile(processedFile);
                ValidationResultsDto results = convertReportToDto(report);
                DetailedValidationReportDto detailedReport = Boolean.TRUE.equals(includeDetailedReport) ?
                        generateDetailedValidationReportFromTtl(report, processedFile, requestId) : null;

                yield ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ApiResponseDto.success(ConversionResponseDto.success(null, results, detailedReport), null));
            }
            default -> throw new UnsupportedFormatException(ErrorCode.UNSUPPORTED_FORMAT.getDefaultMessage());
        };
    }

    @Operation(
            summary = "Konverze slovníku vyhledaného dle IRI do formátu dle OFN a jeho export dle parametrů.",
            description = "Konverze slovníku vyhledaného přes SPARQL do formátu dle OFN a jeho export dle parametrů. Podporuje vyhedávání dle IRI. Formát výstupu konverze podporuje json-ld a ttl. Podporuje validaci dle SHACL. Podporuje generaci výpisu z validace."
    )
    @PostMapping("/ssp/convert")
    public ResponseEntity<ApiResponseDto<ConversionResponseDto>> convertSSPFromIRI(
            @RequestParam(value = "iri") String iri,
            @RequestParam(value = "output", required = false) String output,
            @RequestParam(value = "includeDetailedReport", required = false, defaultValue = "true") Boolean includeDetailedReport,
            @RequestHeader(value = "Accept", required = false) String acceptHeader
    ) throws Exception {
        String requestId = MDC.get(LOG_REQUEST_ID);

        String outputFormat = determineOutputFormat(output, acceptHeader);

        if (iri.isEmpty()) {
            log.warn("Empty IRI conversion attempt");
            throw new IllegalArgumentException("Nebylo vloženo IRI slovníku určeného k převodu.");
        }
        ConversionResult conversionResult = converterService.processSSPOntology(iri);

        ISMDValidationReport report = validationService.validate(conversionResult.getTransformationResult());
        ValidationResultsDto results = convertReportToDto(report);
        DetailedValidationReportDto detailedReport = Boolean.TRUE.equals(includeDetailedReport) ?
                generateDetailedValidationReport(report, conversionResult.getTransformationResult().getOntModel(), requestId) : null;

        ResponseEntity<ApiResponseDto<ConversionResponseDto>> response = getResponseEntity(outputFormat, SSP, conversionResult, results, detailedReport);
        log.info("SSP ontology successfully converted: requestId={}, inputFormat={}, outputFormat={}",
                requestId, SSP, output);
        return response;
    }

    @Operation(
            summary = "Stažení validační zprávy.",
            description = "Stažení validační zprávy z kontroly slovníku dle SHACL. Soubor je ve formátu csv."
    )
    @PostMapping(value = "/convert/detailed-report/csv", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> downloadDetailedValidationReportCSV(
            @RequestBody DetailedReportCsvRequestDto body,
            @RequestParam(value = "filename", required = false, defaultValue = "validation-report") String filename
    ) {
        String requestId = MDC.get(LOG_REQUEST_ID);
        DetailedValidationReportDto detailedReport = body.getDetailedReport();

        log.info("CSV download requested from existing conversion response, filename={}", filename);

        if (detailedReport == null) {
            log.warn("No detailed validation report found in conversion response: requestId={}", requestId);
            throw new IllegalArgumentException("Validační zpráva chybí. Převod je nutné spustit s includeDetailedReport=true.");
        }
        String csvContent = detailedValidationReportService.generateCSV(detailedReport);

        // UTF-8 BOM so that Excel opens Czech text correctly.
        byte[] csvBytes = ("\uFEFF" + csvContent).getBytes(StandardCharsets.UTF_8);

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        String finalFilename = sanitizeDownloadFilename(filename) + "_" + timestamp + ".csv";

        HttpHeaders headers = new HttpHeaders();

        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(finalFilename, StandardCharsets.UTF_8)
                .build());
        headers.setContentLength(csvBytes.length);

        headers.setCacheControl("no-cache, no-store, must-revalidate");
        headers.setPragma("no-cache");
        headers.setExpires(0);

        log.info("CSV report generated successfully: requestId={}, filename={}, size={} bytes",
                requestId, finalFilename, csvBytes.length);

        return ResponseEntity.ok()
                .headers(headers)
                .body(csvBytes);
    }

    private ResponseEntity<ApiResponseDto<ConversionResponseDto>> getResponseEntity(
            String outputFormat, FileFormat fileFormat, ConversionResult conversionResult,
            ValidationResultsDto results, DetailedValidationReportDto detailedReport) throws JsonExportException {
        String requestId = MDC.get(LOG_REQUEST_ID);
        log.debug("Preparing response entity: requestId={}, outputFormat={}", requestId, outputFormat);

        List<ConformanceIssueDto> conformanceIssues =
                ConformanceIssueDto.from(conversionResult.getTransformationResult().conformanceIssues());
        String ontologyData = null;
        if (validationConfiguration.isEnableOntologyViolationDownload()) {
            log.debug("Including ontology data due to validation violations: requestId={}", requestId);
            ontologyData = converterService.exportToTurtle(fileFormat, conversionResult.getTransformationResult());
        } else if (results.getSeverityGroups().stream().anyMatch(r -> r.getSeverity().equalsIgnoreCase(ValidationSeverity.ERROR.getDisplayName()))) {
            ConversionResponseDto body = ConversionResponseDto.success(null, results, detailedReport);
            body.setConformanceIssues(conformanceIssues);
            throw new ValidationReportHasErrorsException(body);
        }

        return switch (outputFormat.toLowerCase()) {
            case "json" -> {
                log.debug("Exporting to JSON: requestId={}", requestId);
                String jsonOutput = converterService.exportToJson(fileFormat, conversionResult.getTransformationResult());
                log.debug("JSON export completed: requestId={}, outputSize={}", requestId, jsonOutput.length());
                yield ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ApiResponseDto.success(ConversionResponseDto.builder()
                                .output(jsonOutput)
                                .validationResults(results)
                                .validationReport(detailedReport)
                                .ontologyData(ontologyData)
                                .conformanceIssues(conformanceIssues)
                                .build(), null));
            }
            case "ttl" -> {
                log.debug("Exporting to Turtle: requestId={}", requestId);
                String ttlOutput = converterService.exportToTurtle(fileFormat, conversionResult.getTransformationResult());
                log.debug("Turtle export completed: requestId={}, outputSize={}", requestId, ttlOutput.length());
                yield ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ApiResponseDto.success(ConversionResponseDto.builder()
                                .output(ttlOutput)
                                .validationResults(results)
                                .validationReport(detailedReport)
                                .ontologyData(ontologyData)
                                .conformanceIssues(conformanceIssues)
                                .build(), null));
            }
            default -> {
                log.warn("Unsupported output format requested: requestId={}, format={}", requestId, outputFormat);
                throw new UnsupportedFormatException("Nepodporovaný výstupní formát: " + outputFormat);
            }
        };
    }

    private String determineOutputFormat(String output, String acceptHeader) {
        if (output != null && !output.isEmpty()) {
            return output.toLowerCase();
        }

        if (acceptHeader != null && !acceptHeader.isEmpty()) {
            if (acceptHeader.contains("application/json")) {
                return "json";
            } else if (acceptHeader.contains("text/turtle") || acceptHeader.contains("application/x-turtle")) {
                return "ttl";
            }
        }

        return "json";
    }

    private ValidationResultsDto convertReportToDto(ISMDValidationReport report) {
        try {
            return validationReportService.convertToDto(report);
        } catch (Exception e) {
            // Fail closed: without results the error gate cannot decide, so never return output.
            log.error("Failed to convert validation report to DTO", e);
            throw new ValidationException("Nepodařilo se sestavit výsledky validace.", e);
        }
    }

    private DetailedValidationReportDto generateDetailedValidationReport(ISMDValidationReport report, OntModel model, String requestId) {
        try {
            log.debug("Generating detailed validation report: requestId={}", requestId);

            DetailedValidationReportDto detailedReport = detailedValidationReportService.generateDetailedReport(
                    report,
                    model
            );

            log.debug("Detailed validation report generated successfully: requestId={}, concepts={}",
                    requestId, detailedReport.validation().size());

            return detailedReport;

        } catch (Exception e) {
            log.error("Failed to generate detailed validation report: requestId={}", requestId, e);
            return null;
        }
    }

    private DetailedValidationReportDto generateDetailedValidationReportFromTtl(ISMDValidationReport report, MultipartFile file, String requestId) {
        try {
            log.debug("Generating detailed validation report: requestId={}", requestId);

            DetailedValidationReportDto detailedReport = detailedValidationReportService.generateDetailedReportFromTtlFile(
                    report,
                    file
            );

            log.debug("Detailed validation report generated successfully: requestId={}, concepts={}",
                    requestId, detailedReport.validation().size());

            return detailedReport;
        } catch (Exception e) {
            log.error("Failed to generate detailed validation report: requestId={}", requestId, e);
            return null;
        }
    }

    /** Letters (incl. Czech), digits, dot, dash, underscore and space only; never empty; max 100 chars. */
    static String sanitizeDownloadFilename(String raw) {
        String cleaned = raw == null ? "" : raw.replaceAll("[^\\p{L}\\p{N}._ -]", "_").strip();
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.isEmpty()) {
            cleaned = "validation-report";
        }
        return cleaned.length() > 100 ? cleaned.substring(0, 100) : cleaned;
    }
}
