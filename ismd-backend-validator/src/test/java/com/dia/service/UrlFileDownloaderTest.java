package com.dia.service;

import com.dia.exception.UrlDownloadException;
import com.dia.utility.UtilityMethods;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Drives the real client against local sockets: a blocked address must never be connected to, and every failure that
 * depends on the target must answer with the same message.
 */
class UrlFileDownloaderTest {

    private static final char[] PASSWORD = "changeit".toCharArray();
    private static final DataSize MAX = DataSize.ofBytes(64);
    private static final byte[] TTL = "@prefix ex: <https://example.org/> .\n".getBytes(StandardCharsets.UTF_8);

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1");

    private static HttpsServer https;
    private static SSLContext trustingTestCert;

    @BeforeAll
    static void startHttpsServer(@TempDir Path dir) throws Exception {
        Path keystore = dir.resolve("test.p12");
        Process keytool = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
                "-storetype", "PKCS12", "-keystore", keystore.toString(),
                "-storepass", "changeit", "-keypass", "changeit")
                .redirectErrorStream(true).start();
        assertEquals(0, keytool.waitFor(), new String(keytool.getInputStream().readAllBytes()));

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keystore.toFile())) {
            ks.load(in, PASSWORD);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, PASSWORD);
        SSLContext serverContext = SSLContext.getInstance("TLS");
        serverContext.init(kmf.getKeyManagers(), null, null);

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        trustingTestCert = SSLContext.getInstance("TLS");
        trustingTestCert.init(null, tmf.getTrustManagers(), null);

        https = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        https.setHttpsConfigurator(new HttpsConfigurator(serverContext));
        https.createContext("/slovnik.ttl", ex -> {
            ex.getResponseHeaders().add("Content-Type", "text/turtle");
            ex.sendResponseHeaders(200, TTL.length);
            ex.getResponseBody().write(TTL);
            ex.close();
        });
        https.createContext("/declared-too-large.ttl", ex -> {
            ex.sendResponseHeaders(200, MAX.toBytes() + 1);
            ex.getResponseBody().write(new byte[(int) MAX.toBytes() + 1]);
            ex.close();
        });
        https.createContext("/chunked-too-large.ttl", ex -> {
            ex.sendResponseHeaders(200, 0);
            ex.getResponseBody().write(new byte[(int) MAX.toBytes() * 4]);
            ex.close();
        });
        https.createContext("/redirect.ttl", ex -> {
            ex.getResponseHeaders().add("Location", "https://127.0.0.1:1/");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        https.createContext("/missing.ttl", ex -> {
            ex.sendResponseHeaders(404, -1);
            ex.close();
        });
        https.start();
    }

    @AfterAll
    static void stopHttpsServer() {
        https.stop(0);
    }

    private static UrlFileDownloader allowingLoopback(int port, SSLContext sslContext) {
        return new UrlFileDownloader(MAX, LOCAL_HOSTS, address -> false, port, sslContext);
    }

    private static String fail(UrlFileDownloader downloader, String url) {
        return assertThrows(UrlDownloadException.class, () -> downloader.download(url)).getMessage();
    }

    // ── Blocked addresses are never connected to ─────────────────────────

    /** The bypasses reported against the text/regex check, plus the forms it already caught. */
    @ParameterizedTest
    @ValueSource(strings = {"[::1]", "[0:0:0:0:0:0:0:1]", "0", "0.0.0.0", "127.0.0.1", "localhost",
            "[::ffff:127.0.0.1]", "2130706433", "[::]"})
    void blockedHost_neverConnects(String host) throws Exception {
        AtomicInteger accepted = new AtomicInteger();
        try (ServerSocket listener = new ServerSocket()) {
            listener.bind(new InetSocketAddress(0));
            listener.setSoTimeout(300);
            UrlFileDownloader downloader = new UrlFileDownloader(
                    MAX, Set.of(host), UtilityMethods::isNonPublicAddress, listener.getLocalPort(), trustingTestCert);

            String message = fail(downloader, "https://" + host + ":" + listener.getLocalPort() + "/slovnik.ttl");

            try (Socket ignored = listener.accept()) {
                accepted.incrementAndGet();
            } catch (SocketTimeoutException expected) {
                // no connection arrived
            }
            assertEquals(UrlFileDownloader.UNREACHABLE, message);
            assertEquals(0, accepted.get(), host + " reached the listener");
            downloader.destroy();
        }
    }

    // ── Input checks ─────────────────────────────────────────────────────

    @Test
    void nonStandardPort_rejectedBeforeAnyLookup() {
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of("example.org"), UtilityMethods::isNonPublicAddress, 443, trustingTestCert);

        assertEquals("Soubor lze stáhnout jen přes HTTPS na standardním portu 443.",
                fail(downloader, "https://example.org:8443/slovnik.ttl"));
    }

    @Test
    void plainHttp_rejected() {
        UrlFileDownloader downloader = allowingLoopback(80, trustingTestCert);

        assertThrows(IllegalArgumentException.class, () -> downloader.download("http://example.org/slovnik.ttl"));
    }

    // ── Allowed hosts ────────────────────────────────────────────────────

    @ParameterizedTest
    @ValueSource(strings = {"https://example.org/a.ttl", "https://data.gov.cz.example.org/a.ttl",
            "https://sub.data.gov.cz/a.ttl", "https://data.gov.cz@example.org/a.ttl",
            "https://example.org/data.gov.cz/a.ttl", "https://example.org?data.gov.cz/a.ttl",
            "https://example.org#@data.gov.cz/a.ttl", "https://127.0.0.1/a.ttl"})
    void hostNotOnList_rejectedBeforeAnyLookup(String url) {
        AtomicInteger lookups = new AtomicInteger();
        UrlFileDownloader downloader = new UrlFileDownloader(MAX, Set.of("data.gov.cz"), address -> {
            lookups.incrementAndGet();
            return true;
        }, 443, trustingTestCert);

        assertEquals("Z této adresy nelze soubor stáhnout. Povolené adresy: data.gov.cz.", fail(downloader, url));
        assertEquals(0, lookups.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "", "/popisujeme", "/sparql/", "/sparql-auth", "/sparql/../popisujeme", "/SPARQL",
            "/sparql%2F..%2Fpopisujeme", "//sparql", "/x?/sparql", "/x#/sparql", "/sparql;x"})
    void pathNotOnList_rejectedBeforeAnyLookup(String path) {
        AtomicInteger lookups = new AtomicInteger();
        UrlFileDownloader downloader = new UrlFileDownloader(MAX, Set.of("slovník.invalid/sparql"), address -> {
            lookups.incrementAndGet();
            return true;
        }, 443, trustingTestCert);

        assertEquals("Z této adresy nelze soubor stáhnout. Povolené adresy: slovník.invalid/sparql.",
                fail(downloader, "https://xn--slovnk-7va.invalid" + path));
        assertEquals(0, lookups.get());
    }

    @Test
    void pathOnList_downloadsWithAnyQuery() throws Exception {
        int port = https.getAddress().getPort();
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of("localhost/slovnik.ttl"), address -> false, port, trustingTestCert);

        assertArrayEquals(TTL, downloader.download("https://localhost:" + port
                + "/slovnik.ttl?query=DESCRIBE%20%3Chttps%3A%2F%2Fexample.org%2Fx%3E&output=text%2Fturtle").getBytes());
    }

    @Test
    void emptyList_disablesDownloads() {
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of(" "), address -> false, 443, trustingTestCert);

        assertEquals(UrlFileDownloader.DISABLED, fail(downloader, "https://data.gov.cz/a.ttl"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not a url", "http://data.gov.cz/a.ttl", "https://data.gov.cz:8443/a.ttl"})
    void emptyList_answersDisabledBeforeCheckingTheUrl(String url) {
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of(), address -> false, 443, trustingTestCert);

        assertEquals(UrlFileDownloader.DISABLED, fail(downloader, url));
    }

    /** An entry that could never match fails startup instead of silently disabling the source. */
    @ParameterizedTest
    @ValueSource(strings = {"https://data.gov.cz", "data.gov.cz:443", "data.gov.cz/", "data.gov.cz/sparql/",
            "user@data.gov.cz", "a.cz,b.cz", "data gov.cz", "data.gov.cz/a?b=c", "data.gov.cz/a#b",
            "data.gov.cz/a%20b", "data.gov.cz/a b", "/sparql", "-data.gov.cz"})
    void malformedEntry_failsConstruction(String entry) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new UrlFileDownloader(
                MAX, Set.of(entry), address -> false, 443, trustingTestCert));

        assertEquals(true, e.getMessage().contains("'" + entry + "'"), e.getMessage());
        assertEquals(true, e.getMessage().contains("conversion.url.allowed-sources"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"data.gov.cz", "Data.Gov.CZ", "data.gov.cz.", "slovník.gov.cz/sparql",
            "data.gov.cz/datový/slovník.ttl", "127.0.0.1", "[2001:db8::1]"})
    void wellFormedEntry_accepted(String entry) {
        UrlFileDownloader.normalizeSource(entry);
    }

    @ParameterizedTest
    @ValueSource(strings = {"data.gov.cz", "data.gov.cz."})
    void trailingDot_matchesEitherWay(String listed) {
        for (String url : Set.of("https://data.gov.cz/a.ttl", "https://data.gov.cz./a.ttl")) {
            UrlFileDownloader downloader = new UrlFileDownloader(
                    MAX, Set.of(listed), address -> true, 443, trustingTestCert);

            assertEquals(UrlFileDownloader.UNREACHABLE, fail(downloader, url), url);
        }
    }

    @Test
    void hostMatch_ignoresCaseAndSpaces() throws Exception {
        int port = https.getAddress().getPort();
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of(" LocalHost "), address -> false, port, trustingTestCert);

        assertArrayEquals(TTL, downloader.download("https://LOCALHOST:" + port + "/slovnik.ttl").getBytes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://xn--slovnk-7va.invalid/a.ttl", "https://slovník.invalid/a.ttl",
            "https://SLOVNÍK.invalid/datový/slovník.ttl"})
    void czechHostOnList_matchesBothForms(String url) {
        for (String listed : Set.of("slovník.invalid", "xn--slovnk-7va.invalid")) {
            UrlFileDownloader downloader = new UrlFileDownloader(
                    MAX, Set.of(listed), address -> true, 443, trustingTestCert);

            assertEquals(UrlFileDownloader.UNREACHABLE, fail(downloader, url));
        }
    }

    @Test
    void czechHostOnList_shownReadablyInMessage() {
        UrlFileDownloader downloader = new UrlFileDownloader(
                MAX, Set.of("xn--slovnk-7va.invalid"), address -> true, 443, trustingTestCert);

        assertEquals("Z této adresy nelze soubor stáhnout. Povolené adresy: slovník.invalid.",
                fail(downloader, "https://example.org/a.ttl"));
    }

    @Test
    void unicodeHost_connectsToItsAsciiForm() throws Exception {
        int port = https.getAddress().getPort();

        assertArrayEquals(TTL, allowingLoopback(port, trustingTestCert)
                .download("https://\uFF4C\uFF4Fcalhost:" + port + "/slovnik.ttl").getBytes());
    }

    // ── One message for every target-dependent failure ───────────────────

    @Test
    void closedPort_genericMessage() throws Exception {
        int closed;
        try (ServerSocket s = new ServerSocket(0)) {
            closed = s.getLocalPort();
        }
        assertEquals(UrlFileDownloader.UNREACHABLE,
                fail(allowingLoopback(closed, trustingTestCert), "https://127.0.0.1:" + closed + "/"));
    }

    /** Was "Unrecognized SSL message": told an open plain-HTTP port apart from a closed one. */
    @Test
    void openPlainPort_genericMessage() throws Exception {
        try (ServerSocket plain = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            Thread responder = new Thread(() -> {
                try (Socket s = plain.accept(); OutputStream out = s.getOutputStream()) {
                    out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                } catch (Exception ignored) {
                    // the client gives up on its own
                }
            });
            responder.start();
            int port = plain.getLocalPort();
            assertEquals(UrlFileDownloader.UNREACHABLE,
                    fail(allowingLoopback(port, trustingTestCert), "https://127.0.0.1:" + port + "/"));
            responder.join(5000);
        }
    }

    /** Was "PKIX path building failed": told an open HTTPS port apart from a closed one. */
    @Test
    void untrustedCertificate_genericMessage() throws Exception {
        int port = https.getAddress().getPort();
        assertEquals(UrlFileDownloader.UNREACHABLE,
                fail(allowingLoopback(port, SSLContext.getDefault()), "https://localhost:" + port + "/slovnik.ttl"));
    }

    // ── A reachable public file ──────────────────────────────────────────

    @Test
    void download_returnsBodyNameAndType() throws Exception {
        int port = https.getAddress().getPort();
        MultipartFile file = allowingLoopback(port, trustingTestCert)
                .download("https://localhost:" + port + "/slovnik.ttl");

        assertArrayEquals(TTL, file.getBytes());
        assertEquals("slovnik.ttl", file.getOriginalFilename());
        assertEquals("text/turtle", file.getContentType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/declared-too-large.ttl", "/chunked-too-large.ttl"})
    void download_overCap_rejected(String path) {
        int port = https.getAddress().getPort();
        assertEquals("Stažený soubor překračuje maximální povolenou velikost 0 MB.",
                fail(allowingLoopback(port, trustingTestCert), "https://localhost:" + port + path));
    }

    @Test
    void download_redirectNotFollowed() {
        int port = https.getAddress().getPort();
        assertEquals("Chyba při stahování souboru z URL. HTTP 302",
                fail(allowingLoopback(port, trustingTestCert), "https://localhost:" + port + "/redirect.ttl"));
    }

    @Test
    void download_notFound_reportsStatus() {
        int port = https.getAddress().getPort();
        assertEquals("Chyba při stahování souboru z URL. HTTP 404",
                fail(allowingLoopback(port, trustingTestCert), "https://localhost:" + port + "/missing.ttl"));
    }
}
