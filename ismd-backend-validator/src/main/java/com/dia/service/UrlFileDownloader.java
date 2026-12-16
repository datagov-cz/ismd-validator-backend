package com.dia.service;

import com.dia.controller.data.UrlMultipartFile;
import com.dia.exception.UrlDownloadException;
import com.dia.utility.UtilityMethods;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.net.URIAuthority;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.UnknownHostException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Downloads the file behind a user-supplied {@code fileUrl} without letting the URL reach the server's own network.
 * <p>
 * The host is resolved exactly once, inside the client's {@link DnsResolver}: every resolved address is checked and
 * the connection goes to those same addresses, so a second lookup cannot return a different (internal) address.
 * Only https on port 443 to a source listed in {@code conversion.url.allowed-sources} is accepted, redirects are not
 * followed, and the body is capped at the upload size.
 * Every failure that depends on the target (blocked address, refused connection, TLS error) answers with the same
 * message, so the response cannot be used to probe internal hosts or ports.
 */
@Slf4j
@Component
public class UrlFileDownloader implements DisposableBean {

    static final String UNREACHABLE = "Soubor z uvedené URL nelze stáhnout.";
    static final String DISABLED = "Převod souboru z URL není povolen. Nahrajte soubor přímo.";
    private static final Set<String> ALLOWED_PROTOCOLS = Set.of("https");
    private static final int HTTPS_PORT = 443;
    private static final Timeout TIMEOUT = Timeout.ofSeconds(30);
    private static final String SOURCES_PROPERTY = "conversion.url.allowed-sources";
    /** A host as listed after IDN conversion: a DNS name, an IPv4 address or a bracketed IPv6 address. */
    private static final Pattern LISTED_HOST = Pattern.compile("[a-z0-9]([a-z0-9.-]*[a-z0-9])?|\\[[0-9a-f:.]+]");

    private final DataSize maxSize;
    private final int allowedPort;
    private final Set<String> allowedSources;
    private final CloseableHttpClient client;

    @Autowired
    public UrlFileDownloader(@Value("${spring.servlet.multipart.max-file-size:10MB}") DataSize maxSize,
                             @Value("${conversion.url.allowed-sources:}") Set<String> allowedSources)
            throws NoSuchAlgorithmException {
        this(maxSize, allowedSources, UtilityMethods::isNonPublicAddress, HTTPS_PORT, SSLContext.getDefault());
    }

    UrlFileDownloader(DataSize maxSize, Set<String> allowedSources, Predicate<InetAddress> blocked, int allowedPort,
                      SSLContext sslContext) {
        this.maxSize = maxSize;
        this.allowedSources = allowedSources.stream()
                .filter(source -> !source.isBlank())
                .map(source -> normalizeSource(source.trim()))
                .collect(Collectors.toCollection(TreeSet::new));
        if (this.allowedSources.isEmpty()) {
            log.info("Conversion from URL is disabled: {} is empty", SOURCES_PROPERTY);
        } else {
            log.info("Conversion from URL allowed for: {}", this.allowedSources);
        }
        this.allowedPort = allowedPort;
        this.client = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(new PublicOnlyDnsResolver(blocked))
                        .setTlsSocketStrategy(ClientTlsStrategyBuilder.create().setSslContext(sslContext).buildClassic())
                        .setDefaultConnectionConfig(ConnectionConfig.custom()
                                .setConnectTimeout(TIMEOUT)
                                .setSocketTimeout(TIMEOUT)
                                .build())
                        .build())
                .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(TIMEOUT).build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableContentCompression()
                .build();
    }

    public MultipartFile download(String fileUrl) {
        // Checked first on purpose: while the feature is off, every URL gets the same answer, valid or not.
        if (allowedSources.isEmpty()) {
            throw new UrlDownloadException(DISABLED);
        }
        URL url = UtilityMethods.validateUrl(fileUrl, ALLOWED_PROTOCOLS);
        int port = url.getPort() == -1 ? url.getDefaultPort() : url.getPort();
        if (port != allowedPort) {
            throw new UrlDownloadException("Soubor lze stáhnout jen přes HTTPS na standardním portu 443.");
        }
        URI uri;
        try {
            uri = new URI(new URL(url.getProtocol(), normalizeHost(url.getHost()), url.getPort(), url.getFile())
                    .toURI().toASCIIString());
        } catch (URISyntaxException | MalformedURLException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Neplatný formát URL.");
        }

        HttpGet request = new HttpGet(uri);
        if (!isAllowedSource(request.getAuthority(), uri.getPath())) {
            log.warn("File download rejected, source is not on the allowed list: url={}", fileUrl);
            throw new UrlDownloadException("Z této adresy nelze soubor stáhnout. Povolené adresy: "
                    + allowedSources.stream().map(IDN::toUnicode).collect(Collectors.joining(", ")) + ".");
        }

        log.info("Downloading file from URL: {}", fileUrl);
        // Never consume the rest of an oversized body: closing the response discards the connection instead.
        try (ClassicHttpResponse response = client.executeOpen(null, request, null)) {
            return toFile(response, url);
        } catch (BlockedAddressException e) {
            log.warn("File download rejected, {}", e.getMessage());
            throw new UrlDownloadException(UNREACHABLE);
        } catch (IOException e) {
            log.warn("File download failed: url={}, cause={}", fileUrl, e.toString());
            throw new UrlDownloadException(UNREACHABLE);
        }
    }

    private boolean isAllowedSource(URIAuthority authority, String path) {
        if (authority == null) {
            return false;
        }
        String host = normalizeHost(authority.getHostName());
        // The path is compared decoded, so a listed path may be written in Czech; this also lets an encoded twin
        // such as /a%2Fb match a listed /a/b. Harmless: the request still goes only to the listed host.
        return allowedSources.contains(host) || allowedSources.contains(host + path);
    }

    /**
     * Normalizes one entry of {@code conversion.url.allowed-sources}: {@code host} allows any path on the host,
     * {@code host/exact/path} only that path (with any query). Anything else fails startup, since an entry that can
     * never match would otherwise disable a source without a word.
     */
    static String normalizeSource(String source) {
        if (source.contains("://")) {
            throw invalidSource(source, "omit the scheme, only https is ever used");
        }
        int slash = source.indexOf('/');
        String host;
        try {
            host = normalizeHost(slash < 0 ? source : source.substring(0, slash));
        } catch (IllegalArgumentException e) {
            throw invalidSource(source, "the host is not a valid domain name");
        }
        if (!LISTED_HOST.matcher(host).matches()) {
            throw invalidSource(source, "give only a host name, without a port, user, spaces or commas");
        }
        if (slash < 0) {
            return host;
        }
        String path = source.substring(slash);
        if (path.endsWith("/")) {
            throw invalidSource(source, "a path must not end with '/'; to allow the whole host, list the host alone");
        }
        if (path.chars().anyMatch(c -> c == '?' || c == '#' || c == '%' || Character.isWhitespace(c))) {
            throw invalidSource(source, "give the path decoded, without query, fragment or spaces");
        }
        return host + path;
    }

    private static IllegalArgumentException invalidSource(String source, String reason) {
        return new IllegalArgumentException("Invalid entry '" + source + "' in " + SOURCES_PROPERTY + ": " + reason);
    }

    /** IDN to ASCII, lower case, and without the trailing dot of a fully qualified name. */
    private static String normalizeHost(String host) {
        String ascii = IDN.toASCII(host).toLowerCase(Locale.ROOT);
        return ascii.endsWith(".") ? ascii.substring(0, ascii.length() - 1) : ascii;
    }

    private MultipartFile toFile(ClassicHttpResponse response, URL url) throws IOException {
        if (response.getCode() != 200) {
            throw new UrlDownloadException("Chyba při stahování souboru z URL. HTTP " + response.getCode());
        }
        HttpEntity entity = response.getEntity();
        if (entity == null) {
            throw new UrlDownloadException("Stažený soubor je prázdný.");
        }
        long maxBytes = maxSize.toBytes();
        if (entity.getContentLength() > maxBytes) {
            throw new UrlDownloadException(tooLargeMessage());
        }
        byte[] content;
        try (InputStream body = entity.getContent()) {
            content = body.readNBytes((int) Math.min(Integer.MAX_VALUE - 8L, maxBytes + 1));
        }
        if (content.length > maxBytes) {
            throw new UrlDownloadException(tooLargeMessage());
        }
        if (content.length == 0) {
            throw new UrlDownloadException("Stažený soubor je prázdný.");
        }

        String filename = UtilityMethods.extractFilenameFromUrl(url);
        Header contentType = response.getFirstHeader("Content-Type");
        log.info("Soubor úspěšně stažen: název={}, velikost={}", filename, content.length);
        return new UrlMultipartFile(content, filename,
                UtilityMethods.extractContentType(contentType == null ? null : contentType.getValue(), filename));
    }

    private String tooLargeMessage() {
        return "Stažený soubor překračuje maximální povolenou velikost " + maxSize.toMegabytes() + " MB.";
    }

    @Override
    public void destroy() throws IOException {
        client.close();
    }

    /** Resolves through the system resolver and refuses the host if any of its addresses is blocked. */
    private static final class PublicOnlyDnsResolver implements DnsResolver {

        private final Predicate<InetAddress> blocked;

        private PublicOnlyDnsResolver(Predicate<InetAddress> blocked) {
            this.blocked = blocked;
        }

        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = SystemDefaultDnsResolver.INSTANCE.resolve(host);
            for (InetAddress address : addresses) {
                if (blocked.test(address)) {
                    throw new BlockedAddressException(host, address);
                }
            }
            return addresses;
        }

        @Override
        public List<InetSocketAddress> resolve(String host, int port) throws UnknownHostException {
            List<InetSocketAddress> endpoints = new ArrayList<>();
            for (InetAddress address : resolve(host)) {
                endpoints.add(new InetSocketAddress(address, port));
            }
            return endpoints;
        }

        @Override
        public String resolveCanonicalHostname(String host) throws UnknownHostException {
            return resolve(host)[0].getCanonicalHostName();
        }
    }

    private static final class BlockedAddressException extends UnknownHostException {
        private BlockedAddressException(String host, InetAddress address) {
            super("host " + host + " resolves to non-public address " + address.getHostAddress());
        }
    }
}
