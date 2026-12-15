package com.dia.enums;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Every error the API returns: the stable code the FE branches on, the HTTP status it travels with, and
 * the message shown when the failure carries no more specific one. The constant name is the wire value.
 */
@Getter
public enum ErrorCode {

    // Request shape
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Požadavek má neplatný formát."),
    MISSING_PARAMETER(HttpStatus.BAD_REQUEST, "Chybí povinný parametr."),
    INVALID_PARAMETER(HttpStatus.BAD_REQUEST, "Parametr má neplatnou hodnotu."),
    REQUEST_VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Neplatná data v požadavku."),
    INVALID_ARGUMENT(HttpStatus.BAD_REQUEST, "Požadavek obsahuje neplatnou hodnotu."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "Nepodporovaný typ požadavku (Content-Type). Požadováno multipart/form-data."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Požadovaný zdroj neexistuje."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Metoda požadavku není pro tento zdroj podporována."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Požadovaný formát odpovědi (Accept) není podporován."),

    // Generic
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Nastala neočekávaná chyba."),
    IO_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Při čtení nebo zápisu dat došlo k chybě."),

    // Upload
    UPLOAD_FILE_MISSING(HttpStatus.BAD_REQUEST, "Nebyl vložen žádný soubor."),
    UPLOAD_FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Nahraný soubor překračuje maximální povolenou velikost."),
    UPLOAD_SOURCE_AMBIGUOUS(HttpStatus.BAD_REQUEST, "Můžete zvolit pouze jeden způsob nahrání slovníků."),
    UPLOAD_MULTIPLE_FILES(HttpStatus.BAD_REQUEST, "Můžete nahrát pouze jeden soubor."),
    UPLOAD_FILE_INVALID(HttpStatus.BAD_REQUEST, "Nahraný soubor je neplatný."),
    UPLOAD_DATA_EMPTY(HttpStatus.BAD_REQUEST, "Nahraný soubor neobsahuje žádná data."),
    UPLOAD_URL_REJECTED(HttpStatus.BAD_REQUEST, "Soubor z uvedené URL nelze stáhnout."),
    UPLOAD_CONVERSION_DISABLED(HttpStatus.SERVICE_UNAVAILABLE,
            "Převod souborů pro nahrání do nástroje ISMD je ve validátoru vypnutý."),
    UNSUPPORTED_FORMAT(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Nepodporovaný formát souboru."),
    RDF_FORMAT_INVALID(HttpStatus.BAD_REQUEST, "Formát RDF dat je neplatný."),

    // Conversion
    FILE_PARSE_FAILED(HttpStatus.BAD_REQUEST, "Soubor se nepodařilo načíst."),
    EXCEL_READ_FAILED(HttpStatus.BAD_REQUEST, "Soubor Excel se nepodařilo načíst."),
    VOCABULARY_NAME_MISSING(HttpStatus.BAD_REQUEST, "Slovník nemá vyplněný název."),
    VOCABULARY_DUPLICATE_CONCEPT_NAMES(HttpStatus.BAD_REQUEST, "Slovník obsahuje více pojmů se stejným názvem."),
    VOCABULARY_OFN_NONCONFORMANT(HttpStatus.BAD_REQUEST, "Slovník nesplňuje standard OFN Slovníky."),
    CONVERSION_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Převod slovníku selhal."),
    EXPORT_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Export slovníku selhal."),
    SPARQL_ENDPOINT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Zdroj dat není momentálně dostupný."),

    // Validation
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validace selhala."),
    /** The SHACL workers are all busy: the validator is overloaded, so a client may retry later. */
    VALIDATION_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "Validátor je přetížen, zkuste to prosím později."),
    /** The SHACL run took longer than allowed: the vocabulary is too heavy, retrying will not help. */
    VALIDATION_TIMEOUT(HttpStatus.UNPROCESSABLE_CONTENT, "Validace slovníku nedoběhla v časovém limitu."),
    VALIDATION_ENGINE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Validaci se nepodařilo provést."),
    VALIDATION_REPORT_HAS_ERRORS(HttpStatus.BAD_REQUEST, "Validační zpráva obsahuje chyby."),
    VALIDATION_CONFIGURATION_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Konfigurace validačních pravidel je neplatná.");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }
}