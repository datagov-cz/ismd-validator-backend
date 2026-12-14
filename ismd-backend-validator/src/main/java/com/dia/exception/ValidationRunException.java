package com.dia.exception;

import com.dia.enums.ErrorCode;
import lombok.Getter;

/**
 * The SHACL validation could not produce a report: the workers were busy, the run took too long, or the engine
 * failed. It is never turned into a result of the report, so a caller cannot mistake it for a finding in the
 * vocabulary; it travels as its own error code instead.
 */
@Getter
public class ValidationRunException extends ValidationException {

    private final ErrorCode errorCode;

    private ValidationRunException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    /** No worker became free within {@code queueTimeoutMs}. */
    public static ValidationRunException busy(long queueTimeoutMs) {
        return new ValidationRunException(ErrorCode.VALIDATION_BUSY, String.format(
                "Validátor je přetížen: validace nezačala do %d s. Zkuste to prosím později.",
                queueTimeoutMs / 1000), null);
    }

    /** The run did not finish within {@code timeoutMs}. */
    public static ValidationRunException timedOut(long timeoutMs) {
        return new ValidationRunException(ErrorCode.VALIDATION_TIMEOUT, String.format(
                "Validace slovníku nedoběhla do %d s. Slovník je pro validaci příliš rozsáhlý.",
                timeoutMs / 1000), null);
    }

    public static ValidationRunException failed(Throwable cause) {
        return new ValidationRunException(ErrorCode.VALIDATION_ENGINE_FAILED,
                ErrorCode.VALIDATION_ENGINE_FAILED.getDefaultMessage(), cause);
    }
}
