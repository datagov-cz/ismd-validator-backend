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
        return new UrlFileDownloader(MAX, address -> false, port, sslContext);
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
                    MAX, UtilityMethods::isNonPublicAddress, listener.getLocalPort(), trustingTestCert);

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
                MAX, UtilityMethods::isNonPublicAddress, 443, trustingTestCert);

        assertEquals("Soubor lze stáhnout jen přes HTTPS na standardním portu 443.",
                fail(downloader, "https://example.org:8443/slovnik.ttl"));
    }

    @Test
    void plainHttp_rejected() {
        UrlFileDownloader downloader = allowingLoopback(80, trustingTestCert);

        assertThrows(IllegalArgumentException.class, () -> downloader.download("http://example.org/slovnik.ttl"));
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
