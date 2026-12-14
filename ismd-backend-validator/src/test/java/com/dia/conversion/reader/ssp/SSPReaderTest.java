package com.dia.conversion.reader.ssp;

import com.dia.conversion.data.OntologyData;
import com.dia.conversion.reader.ssp.config.SPARQLConfiguration;
import com.dia.validation.sparql.SparqlEndpointUnavailableException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link SSPReader} against a stub SSP endpoint ({@link HttpServer}): the IRI check, fail-closed queries, the query
 * timeout and the circuit breaker. The stub answers each query by what it asks for.
 */
class SSPReaderTest {

    private static final String VOCABULARY = "https://slovník.gov.cz/agendový/a1/";
    private static final String CONCEPT = VOCABULARY + "pojem/osoba";
    private static final String TYP_OBJEKTU = "https://slovník.gov.cz/základní/pojem/typ-objektu";
    private static final String EMPTY = ("{\"head\":{\"vars\":[]},\"results\":{\"bindings\":[]}}");

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ---------- IRI check ----------

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "urn:x:slovník",                                 // not http(s): was accepted before
            "urn:a\">x",                                     // breaks out of the "%s" literal
            "https://slovník.gov.cz/a\") } DROP ALL #",      // quote and brace
            "https://slovník.gov.cz/a b",                    // whitespace
            "https://slovník.gov.cz/a\\u0022",               // backslash
            "relative/path",
            "not an iri"})
    void unsafeIri_isRefusedBeforeAnyQuery(String iri) throws IOException {
        SSPReader reader = readerFor(start(q -> new Answer(200, EMPTY, 0)), 2_000, 5);

        assertThatThrownBy(() -> reader.readOntology(iri)).isInstanceOf(IllegalArgumentException.class);
        assertThat(requests).hasValue(0);
    }

    // ---------- reading ----------

    @Test
    void readsVocabulary_andNoRowsIsNotAFailure() throws IOException {
        SSPReader reader = readerFor(start(SSPReaderTest::vocabularyWithOneClass), 2_000, 5);

        OntologyData data = reader.readOntology(VOCABULARY);

        assertThat(data.getVocabularyMetadata().getName()).isEqualTo("Testovací slovník");
        assertThat(data.getClasses()).singleElement()
                .satisfies(c -> assertThat(c.getName()).isEqualTo("Osoba"));
        assertThat(data.getProperties()).isEmpty();
        assertThat(data.getRelationships()).isEmpty();
        assertThat(data.getHierarchies()).isEmpty();
    }

    @Test
    void malformedRows_areSkipped_notAnOutage() throws IOException {
        // A literal where an IRI belongs is bad data in one vocabulary, not an SSP failure: the row is skipped,
        // the conversion succeeds, and nothing counts toward the breaker (threshold 1 would open on one failure).
        SSPReader reader = readerFor(start(q -> {
            if (asks(q, "concept")) {
                return new Answer(200, "{\"head\":{\"vars\":[\"concept\",\"prefLabel\",\"broader\"]},"
                        + "\"results\":{\"bindings\":["
                        + "{\"concept\":" + uri(CONCEPT) + ",\"prefLabel\":" + literal("Osoba")
                        + ",\"broader\":" + literal("nadřazený pojem jako text") + "},"
                        + "{\"concept\":" + literal("pojem jako text") + "}]}}", 0);
            }
            if (asks(q, "element")) {
                return new Answer(200, "{\"head\":{\"vars\":[\"element\",\"type\"]},\"results\":{\"bindings\":["
                        + "{\"element\":" + uri(CONCEPT) + ",\"type\":" + uri(TYP_OBJEKTU) + "},"
                        + "{\"element\":" + uri(VOCABULARY + "pojem/jiný") + ",\"type\":" + literal("typ") + "}]}}", 0);
            }
            if (asks(q, "child")) {
                return new Answer(200, "{\"head\":{\"vars\":[\"child\",\"parent\"]},\"results\":{\"bindings\":[{"
                        + "\"child\":" + uri(CONCEPT) + ",\"parent\":" + literal("rodič") + "}]}}", 0);
            }
            return vocabularyWithOneClass(q);
        }), 2_000, 1);

        for (int i = 0; i < 2; i++) {
            OntologyData data = reader.readOntology(VOCABULARY);
            assertThat(data.getClasses()).singleElement().satisfies(c -> {
                assertThat(c.getName()).isEqualTo("Osoba");
                assertThat(c.getBroaderConcepts()).isEmpty();
            });
            assertThat(data.getHierarchies()).isEmpty();
        }
    }

    // ---------- fail closed ----------

    @Test
    void firstQueryFails_conversionFailsClosed() throws IOException {
        SSPReader reader = readerFor(start(q -> new Answer(500, "boom", 0)), 2_000, 5);

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class)
                .satisfies(e -> assertThat(((SparqlEndpointUnavailableException) e).getEndpointLabel()).isEqualTo("SSP"));
    }

    @Test
    void laterQueryFails_noPartialVocabularyIsReturned() throws IOException {
        // Metadata, concepts and types answer; the hierarchy query (the last one) fails.
        SSPReader reader = readerFor(start(q -> asks(q, "child")
                ? new Answer(503, "unavailable", 0)
                : vocabularyWithOneClass(q)), 2_000, 5);

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class);
    }

    @Test
    void unreadableAnswer_failsClosed() throws IOException {
        SSPReader reader = readerFor(start(q -> new Answer(200, "<html>not SPARQL results</html>", 0)), 2_000, 5);

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class);
    }

    @Test
    void slowQuery_timesOut() throws IOException {
        SSPReader reader = readerFor(start(q -> new Answer(200, EMPTY, 3_000)), 300, 5);

        long start = System.nanoTime();
        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_500);
    }

    @Test
    void endpointNotConfigured_failsClosed() {
        SSPReader reader = readerFor("", 2_000, 5);

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class);
    }

    // ---------- circuit breaker ----------

    @Test
    void breakerOpensAfterThreshold_thenFailsFastWithoutCallingSsp() throws IOException {
        SSPReader reader = readerFor(start(q -> new Answer(500, "boom", 0)), 2_000, 2);

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                    .isInstanceOf(SparqlEndpointUnavailableException.class);
        }
        int callsBeforeOpen = requests.get();

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class)
                .hasMessageContaining("circuit breaker open");
        assertThat(requests).hasValue(callsBeforeOpen);
    }

    @Test
    void successBetweenFailures_resetsTheFailureCount() throws IOException {
        // A successful conversion between failures resets the count: only consecutive failures open the breaker.
        AtomicInteger mode = new AtomicInteger();
        SSPReader reader = readerFor(start(q -> mode.get() == 0
                ? new Answer(500, "boom", 0)
                : vocabularyWithOneClass(q)), 2_000, 2);

        assertThatThrownBy(() -> reader.readOntology(VOCABULARY)).isInstanceOf(SparqlEndpointUnavailableException.class);
        mode.set(1);
        assertThat(reader.readOntology(VOCABULARY).getClasses()).hasSize(1);
        mode.set(0);
        assertThatThrownBy(() -> reader.readOntology(VOCABULARY))
                .isInstanceOf(SparqlEndpointUnavailableException.class)
                .hasMessageNotContaining("circuit breaker open");
    }

    // ---------- stub ----------

    private record Answer(int status, String body, long delayMs) {
    }

    private String start(Function<String, Answer> answer) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sparql", exchange -> respond(exchange, answer.apply(query(exchange))));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/sparql";
    }

    private void respond(HttpExchange exchange, Answer answer) throws IOException {
        requests.incrementAndGet();
        if (answer.delayMs() > 0) {
            try {
                Thread.sleep(answer.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/sparql-results+json");
        try {
            exchange.sendResponseHeaders(answer.status(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } catch (IOException clientGone) {
            // the reader timed out and closed the connection
        }
    }

    /** The query text, whether sent as a form ({@code query=...}) or as the raw body. */
    private static String query(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String raw = exchange.getRequestURI().getRawQuery();
        String all = body + "&" + (raw == null ? "" : raw);
        return URLDecoder.decode(all, StandardCharsets.UTF_8);
    }

    private static Answer vocabularyWithOneClass(String query) {
        if (asks(query, "title")) {
            return new Answer(200, (bindings("title", literal("Testovací slovník"))), 0);
        }
        if (asks(query, "concept")) {
            return new Answer(200, ("{\"head\":{\"vars\":[\"concept\",\"prefLabel\"]},\"results\":{\"bindings\":[{"
                    + "\"concept\":" + uri(CONCEPT) + ",\"prefLabel\":" + literal("Osoba") + "}]}}"), 0);
        }
        if (asks(query, "element")) {
            return new Answer(200, ("{\"head\":{\"vars\":[\"element\",\"type\"]},\"results\":{\"bindings\":[{"
                    + "\"element\":" + uri(CONCEPT) + ",\"type\":" + uri(TYP_OBJEKTU) + "}]}}"), 0);
        }
        return new Answer(200, EMPTY, 0);
    }

    /** Whether the query uses variable {@code var} (whole name: {@code ?element} is not {@code ?elementType}). */
    private static boolean asks(String query, String var) {
        return java.util.regex.Pattern.compile("\\?" + var + "\\b").matcher(query).find();
    }

    private static String bindings(String var, String value) {
        return "{\"head\":{\"vars\":[\"" + var + "\"]},\"results\":{\"bindings\":[{\"" + var + "\":" + value + "}]}}";
    }

    private static String uri(String iri) {
        return "{\"type\":\"uri\",\"value\":\"" + iri + "\"}";
    }

    private static String literal(String text) {
        return "{\"type\":\"literal\",\"value\":\"" + text + "\"}";
    }

    private SSPReader readerFor(String endpoint, int timeoutMs, int failureThreshold) {
        SPARQLConfiguration config = new SPARQLConfiguration();
        config.setSparqlEndpoint(endpoint);
        config.setTimeoutMs(timeoutMs);
        config.getCircuitBreaker().setFailureThreshold(failureThreshold);
        config.getCircuitBreaker().setCooldownMs(30_000);
        return new SSPReader(config);
    }
}
