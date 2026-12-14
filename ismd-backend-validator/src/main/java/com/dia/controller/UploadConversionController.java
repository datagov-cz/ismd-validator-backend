package com.dia.controller;

import com.dia.controller.dto.ApiResponseDto;
import com.dia.controller.dto.ConformanceIssueDto;
import com.dia.controller.dto.ConversionResponseDto;
import com.dia.conversion.data.ConversionResult;
import com.dia.enums.ErrorCode;
import com.dia.enums.FileFormat;
import com.dia.exception.UnsupportedFormatException;
import com.dia.exception.UploadRequestException;
import com.dia.service.ConverterService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * Conversion for the ISMD tool's vocabulary upload: the file is converted to Turtle without the SHACL and NKD
 * checks, because the tool stores the result through its own upload checks and requests the validation report on
 * what it stored. The validator's own conversion keeps its error gate ({@code enable-ontology-violation-download}).
 */
@RestController
@RequestMapping("/api/converter")
@Slf4j
public class UploadConversionController {

    static final String UNSUPPORTED_INPUT_MESSAGE = "Nepodporovaný formát souboru. Převést lze sešit Excel (.xlsx), "
            + "export z Archi (.xml) nebo export z Enterprise Architect (.xml, .xmi). Soubor XML musí být export "
            + "modelu, ne jiný dokument XML.";

    private final ConverterService converterService;
    private final boolean enabled;

    public UploadConversionController(ConverterService converterService,
                                      @Value("${conversion.upload.enabled:true}") boolean enabled) {
        this.converterService = converterService;
        this.enabled = enabled;
    }

    @Operation(
            summary = "Převod slovníku ze souboru do Turtle pro nahrání do nástroje ISMD, bez validace.",
            description = "Převede sešit Excel, export z Archi nebo z Enterprise Architect do Turtle dle OFN "
                    + "Slovníky. Nespouští SHACL ani kontroly proti NKD a vrací výstup i pro slovník s chybami; "
                    + "převod odmítne jen soubor, který nelze převést. Přijímá jen jeden soubor, ne URL."
    )
    @PostMapping("/upload-conversion")
    public ResponseEntity<ApiResponseDto<ConversionResponseDto>> convertForUpload(
            @RequestParam(value = "file", required = false) MultipartFile file,
            HttpServletRequest request
    ) throws Exception {
        if (!enabled) {
            throw new UploadRequestException(ErrorCode.UPLOAD_CONVERSION_DISABLED);
        }
        if (!ConversionInput.isSingleFile(request)) {
            throw new UploadRequestException(ErrorCode.UPLOAD_MULTIPLE_FILES);
        }
        if (file == null || file.isEmpty()) {
            throw new UploadRequestException(ErrorCode.UPLOAD_FILE_MISSING);
        }
        FileFormat format = ConversionInput.formatOf(file);
        log.info("Upload conversion requested: filename={}, size={}, format={}",
                file.getOriginalFilename(), file.getSize(), format);

        ConversionResult result = switch (format) {
            case XLSX -> converterService.processExcelFile(file);
            case ARCHI_XML -> converterService.processArchiFile(new String(file.getBytes(), StandardCharsets.UTF_8));
            case XMI -> converterService.processEAFile(file);
            default -> throw new UnsupportedFormatException(UNSUPPORTED_INPUT_MESSAGE);
        };

        ConversionResponseDto body = ConversionResponseDto.builder()
                .output(converterService.exportToTurtle(format, result.getTransformationResult()))
                .conformanceIssues(ConformanceIssueDto.from(result.getTransformationResult().conformanceIssues()))
                .build();
        log.info("Upload conversion completed: format={}, conformanceIssues={}",
                format, body.getConformanceIssues().size());
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(ApiResponseDto.success(body, null));
    }
}
