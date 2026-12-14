package com.dia.validation.sparql;

import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.sparql.exec.http.QueryExecutionHTTPBuilder;
import org.apache.jena.sparql.exec.http.QuerySendMode;

import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Executes SPARQL queries against an external HTTP endpoint (the NKD corpus, SSP),
 * applying an endpoint-empty pre-check, a configured per-call timeout,
 * and uniform exception handling via {@link SparqlExceptionMapper}.
 *
 * <p>Plain Java class, not a Spring bean — each client (corpus, SSP reader) injects
 * its {@code @ConfigurationProperties} and builds its executor in the constructor.
 * There is intentionally <strong>no retry loop</strong>; resilience is
 * timeout + circuit breaker applied by the caller, which decides whether a failure is
 * lenient (corpus) or fails the request (SSP). The strict {@link #select} throws on
 * failure so the breaker upstream can count it.
 */
@Slf4j
public final class HttpSparqlExecutor {

    private final String endpointLabel;
    private final String endpointUrl;
    private final int timeoutMs;
    /** How the query travels; {@code null} leaves Jena's default (GET, POST for a long query). */
    private final QuerySendMode sendMode;

    /**
     * @param endpointLabel short readable name (e.g. {@code "NKD"}), surfaced in
     *                      log lines and exception messages.
     * @param endpointUrl   the SPARQL endpoint URL; may be blank/null (empty config), in
     *                      which case {@link #select} fails fast via {@link #requireConfigured}.
     * @param timeoutMs     per-query timeout in milliseconds.
     */
    public HttpSparqlExecutor(String endpointLabel, String endpointUrl, int timeoutMs) {
        this(endpointLabel, endpointUrl, timeoutMs, null);
    }

    /** @param sendMode how the query travels, e.g. {@link QuerySendMode#asPost}; {@code null} for Jena's default. */
    public HttpSparqlExecutor(String endpointLabel, String endpointUrl, int timeoutMs, QuerySendMode sendMode) {
        this.endpointLabel = endpointLabel;
        this.endpointUrl = endpointUrl;
        this.timeoutMs = timeoutMs;
        this.sendMode = sendMode;
    }

    /**
     * Run a SELECT, mapping the {@link ResultSet} with {@code mapper}. The mapper is
     * invoked while the {@link QueryExecution} is still open, so streaming mappers are
     * safe. Strict mode: failures surface as {@link SparqlEndpointUnavailableException}.
     */
    public <T> T select(String operationLabel, String query, Function<ResultSet, T> mapper) {
        requireConfigured();
        return SparqlExceptionMapper.strict(
                operationLabel,
                SparqlEndpointUnavailableException.class,
                () -> {
                    QueryExecutionHTTPBuilder builder = QueryExecutionHTTPBuilder.service(endpointUrl)
                            .query(query)
                            .timeout(timeoutMs, TimeUnit.MILLISECONDS);
                    if (sendMode != null) {
                        builder.sendMode(sendMode);
                    }
                    try (QueryExecution qe = builder.build()) {
                        return mapper.apply(qe.execSelect());
                    }
                },
                (msg, cause) -> new SparqlEndpointUnavailableException(endpointLabel, msg, cause));
    }

    public boolean isConfigured() {
        return endpointUrl != null && !endpointUrl.trim().isEmpty();
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new SparqlEndpointUnavailableException(
                    endpointLabel, endpointLabel + " endpoint not configured");
        }
    }
}
