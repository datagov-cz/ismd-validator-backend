package com.dia.validation.global;

import com.dia.validation.config.GlobalValidationConfiguration;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Row-mapping and fail-open paths of {@link CorpusSparqlClient} not exercised by {@link CorpusSparqlClientTest}:
 * the label fetch, and rows whose bindings are missing or of the wrong kind.
 */
class CorpusSparqlClientBranchTest {

    private static final String POJEM = CorpusSparqlClient.TYPE_POJEM;
    private static final String IRI_A = "https://slovník.gov.cz/a";
    private static final String IRI_B = "https://slovník.gov.cz/b";

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private CorpusSparqlClient clientServing(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sparql", exchange -> {
            hits.incrementAndGet();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/sparql-results+json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        GlobalValidationConfiguration cfg = new GlobalValidationConfiguration();
        cfg.getSparql().setEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/sparql");
        cfg.getSparql().setTimeout(2000);
        return new CorpusSparqlClient(cfg);
    }

    private static String results(String vars, String... rows) {
        return "{\"head\":{\"vars\":[" + vars + "]},\"results\":{\"bindings\":[" + String.join(",", rows) + "]}}";
    }

    private static String uri(String var, String value) {
        return "\"" + var + "\":{\"type\":\"uri\",\"value\":\"" + value + "\"}";
    }

    private static String lit(String var, String value) {
        return "\"" + var + "\":{\"type\":\"literal\",\"value\":\"" + value + "\"}";
    }

    private static String langLit(String var, String value, String lang) {
        return "\"" + var + "\":{\"type\":\"literal\",\"value\":\"" + value + "\",\"xml:lang\":\"" + lang + "\"}";
    }

    @Test
    void fetchCorpusLabels_mapsTaggedAndUntaggedLabels_andSkipsIncompleteRows() throws IOException {
        CorpusSparqlClient client = clientServing(200, results("\"s\",\"l\"",
                "{" + uri("s", IRI_A) + "," + langLit("l", "Osoba", "cs") + "}",
                "{" + uri("s", IRI_A) + "," + lit("l", "Bez jazyka") + "}",
                "{" + uri("s", IRI_B) + "}",                                  // no label -> skipped
                "{" + lit("s", "not-an-iri") + "," + lit("l", "x") + "}",     // subject not a resource -> skipped
                "{" + uri("s", IRI_B) + "," + uri("l", "https://x/iri-label") + "}")); // label not a literal -> skipped

        List<CorpusSparqlClient.IriLabel> labels = client.fetchCorpusLabels(List.of(IRI_A, IRI_B), POJEM);

        assertThat(labels).containsExactly(
                new CorpusSparqlClient.IriLabel(IRI_A, "cs", "Osoba"),
                new CorpusSparqlClient.IriLabel(IRI_A, "", "Bez jazyka"));
    }

    @Test
    void fetchCorpusLabels_onlyUnsafeIris_issuesNoQuery() throws IOException {
        CorpusSparqlClient client = clientServing(200, results("\"s\",\"l\""));

        assertThat(client.fetchCorpusLabels(List.of("not a uri", "https://x/a>b"), POJEM)).isEmpty();
        assertThat(hits.get()).isZero();
    }

    @Test
    void fetchCorpusLabels_serverError_failsOpenAndIsTracked() throws IOException {
        CorpusSparqlClient client = clientServing(500, "boom");
        CorpusLookupTracker tracker = new CorpusLookupTracker();

        assertThat(client.fetchCorpusLabels(List.of(IRI_A), POJEM, tracker)).isEmpty();
        assertThat(tracker.anyFailed()).isTrue();
        assertThat(tracker.failedOperations()).contains("corpus same-IRI labels");
    }

    @Test
    void fetchCorpusLabels_unconfigured_returnsEmptyWithoutFailure() {
        CorpusSparqlClient client = new CorpusSparqlClient(new GlobalValidationConfiguration());
        CorpusLookupTracker tracker = new CorpusLookupTracker();

        assertThat(client.fetchCorpusLabels(List.of(IRI_A), POJEM, tracker)).isEmpty();
        assertThat(tracker.anyFailed()).isFalse();
    }

    @Test
    void findExistingIris_skipsRowsWhoseSubjectIsNotAResource() throws IOException {
        CorpusSparqlClient client = clientServing(200, results("\"s\"",
                "{" + uri("s", IRI_A) + "}",
                "{" + lit("s", IRI_B) + "}",
                "{}"));

        assertThat(client.findExistingIris(List.of(IRI_A, IRI_B), POJEM)).containsExactly(IRI_A);
    }

    @Test
    void findOtherIrisByLabel_skipsIncompleteRows_andTreatsMissingLangAsUntagged() throws IOException {
        CorpusSparqlClient client = clientServing(200, results("\"name\",\"lang\",\"other\"",
                "{" + lit("name", "Osoba") + "," + uri("other", "https://slovník.gov.cz/no-lang") + "}",
                "{" + lit("lang", "cs") + "," + uri("other", "https://slovník.gov.cz/no-name") + "}",
                "{" + lit("name", "Osoba") + "," + lit("lang", "cs") + "}",
                "{" + lit("name", "Osoba") + "," + lit("lang", "cs") + "," + lit("other", "literal-other") + "}"));

        Map<CandidateNode.Label, List<String>> byLabel = client.findOtherIrisByLabel(
                Set.of(new CandidateNode.Label("", "Osoba")), POJEM, Set.of());

        assertThat(byLabel).containsOnlyKeys(new CandidateNode.Label("", "Osoba"));
        assertThat(byLabel.get(new CandidateNode.Label("", "Osoba")))
                .containsExactly("https://slovník.gov.cz/no-lang");
    }

    @Test
    void findOtherIrisByLabel_groupsSeveralConflictsUnderOneLabel() throws IOException {
        CorpusSparqlClient client = clientServing(200, results("\"name\",\"lang\",\"other\"",
                "{" + lit("name", "Osoba") + "," + lit("lang", "cs") + "," + uri("other", "https://slovník.gov.cz/o1") + "}",
                "{" + lit("name", "Osoba") + "," + lit("lang", "cs") + "," + uri("other", "https://slovník.gov.cz/o2") + "}"));

        Map<CandidateNode.Label, List<String>> byLabel = client.findOtherIrisByLabel(
                Set.of(new CandidateNode.Label("cs", "Osoba")), POJEM, Set.of());

        assertThat(byLabel.get(new CandidateNode.Label("cs", "Osoba")))
                .containsExactly("https://slovník.gov.cz/o1", "https://slovník.gov.cz/o2");
    }
}
