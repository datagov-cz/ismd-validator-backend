package com.dia.service;

import com.dia.exception.UrlDownloadException;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Response shapes of {@link UrlFileDownloader} not covered by {@link UrlFileDownloaderTest}: empty and untyped bodies. */
class UrlFileDownloaderBranchTest {

    private static final char[] PASSWORD = "changeit".toCharArray();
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
        https.createContext("/no-body.ttl", ex -> {
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        https.createContext("/chunked-empty.ttl", ex -> {
            ex.sendResponseHeaders(200, 0);
            ex.close();
        });
        https.createContext("/untyped.ttl", ex -> {
            ex.sendResponseHeaders(200, TTL.length);
            ex.getResponseBody().write(TTL);
            ex.close();
        });
        https.start();
    }

    @AfterAll
    static void stopHttpsServer() {
        https.stop(0);
    }

    private static UrlFileDownloader downloader() {
        return new UrlFileDownloader(DataSize.ofBytes(64), Set.of("localhost"), address -> false,
                https.getAddress().getPort(), trustingTestCert);
    }

    private static String url(String path) {
        return "https://localhost:" + https.getAddress().getPort() + path;
    }

    @ParameterizedTest
    @ValueSource(strings = {"/no-body.ttl", "/chunked-empty.ttl"})
    void emptyBody_isRejectedAsEmptyFile(String path) {
        UrlDownloadException e = assertThrows(UrlDownloadException.class, () -> downloader().download(url(path)));
        assertEquals("Stažený soubor je prázdný.", e.getMessage());
    }

    @Test
    void missingContentType_isGuessedFromTheFileName() throws Exception {
        MultipartFile file = downloader().download(url("/untyped.ttl"));

        assertArrayEquals(TTL, file.getBytes());
        assertEquals("untyped.ttl", file.getOriginalFilename());
        assertEquals("text/turtle", file.getContentType());
    }
}
