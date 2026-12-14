package com.dia.validation.sparql;

import lombok.Getter;

/**
 * An external SPARQL endpoint is unreachable, returning errors, or returning data we can't parse.
 *
 * <p>Mirrors {@code ismd-tool-backend}'s exception of the same name. How it reaches the caller depends on the
 * endpoint: NKD corpus lookups catch it leniently (see {@code CorpusSparqlClient}), so a corpus outage degrades a
 * global check to "not checked"; the SSP reader lets it through, and the global handler answers 503
 * {@code SPARQL_ENDPOINT_UNAVAILABLE}, because a vocabulary read in part must not be converted.
 * {@link HttpSparqlExecutor} and {@link SparqlCircuitBreaker} key their behaviour off it.
 *
 * <p>{@code endpointLabel} identifies which upstream failed (e.g. {@code "NKD"}, {@code "SSP"}).
 */
@Getter
public class SparqlEndpointUnavailableException extends RuntimeException {

    private final String endpointLabel;

    public SparqlEndpointUnavailableException(String endpointLabel, String message) {
        super(message);
        this.endpointLabel = endpointLabel;
    }

    public SparqlEndpointUnavailableException(String endpointLabel, String message, Throwable cause) {
        super(message, cause);
        this.endpointLabel = endpointLabel;
    }
}
