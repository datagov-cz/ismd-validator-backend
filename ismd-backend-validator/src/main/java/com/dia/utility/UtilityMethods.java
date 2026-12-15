package com.dia.utility;

import com.dia.exception.ConversionException;
import com.dia.exception.UnsupportedFormatException;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.dia.constants.VocabularyConstants.*;
import static org.apache.commons.lang3.ObjectUtils.isEmpty;

@UtilityClass
@Slf4j
public class UtilityMethods {

    public boolean isValidFirstChar(char ch) {
        return isLetterOrUnderscore(ch) || Character.isDigit(ch) || ch == ':';
    }

    public boolean isValidSubsequentChar(char ch) {
        return isLetterOrUnderscore(ch) || Character.isDigit(ch) || ch == '-' ||
                ch == '.' || ch == ':' ||
                ch == '·' ||
                (ch >= '̀' && ch <= 'ͯ') ||
                (ch >= '‿' && ch <= '⁀');
    }

    public boolean isLetterOrUnderscore(char ch) {
        return Character.isLetter(ch) || ch == '_';
    }

    public boolean isValidUrl(String url) {
        try {
            java.net.URI uri = new java.net.URI(url);
            return uri.getScheme() != null && uri.getHost() != null;
        } catch (Exception e) {
            return false;
        }
    }

    public String ensureNamespaceEndsWithDelimiter(String namespace) {
        if (!namespace.endsWith("/") && !namespace.endsWith("#")) {
            return namespace + "/";
        }
        return namespace;
    }

    /**
     * Removes trailing slashes from an IRI, e.g. ".../par_2/odst_1/" becomes ".../par_2/odst_1".
     * The "//" following the scheme is never touched.
     */
    public String removeTrailingSlash(String iri) {
        if (iri == null) {
            return null;
        }

        String result = iri;
        while (result.endsWith("/") && !result.endsWith("://")) {
            result = result.substring(0, result.length() - 1);
        }

        return result;
    }

    public boolean looksLikeId(String name) {
        return name != null &&
                (name.matches("id-[0-9a-f]{8}.*") ||
                        name.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
    }

    public String sanitizeForIRI(String input) {
        if (input == null || input.isEmpty()) {
            return "unnamed";
        }

        String lowercased = input.toLowerCase();

        StringBuilder result = new StringBuilder();
        boolean isFirst = true;

        for (int i = 0; i < lowercased.length(); i++) {
            char ch = lowercased.charAt(i);

            if (isFirst) {
                if (UtilityMethods.isValidFirstChar(ch)) {
                    result.append(ch);
                    isFirst = false;
                } else {
                    result.append('-');
                }
            } else {
                if (UtilityMethods.isValidSubsequentChar(ch)) {
                    result.append(ch);
                } else {
                    result.append('-');
                }
            }
        }

        String sanitized = result.toString().replaceAll("-+", "-");
        sanitized = sanitized.replaceAll("-+$", "");
        sanitized = sanitized.replaceAll("^-+", "");

        return sanitized.isEmpty() ? "unnamed" : sanitized;
    }

    public Map<String, Object> filterMap(Map<String, Object> map) {
        Map<String, Object> result = new LinkedHashMap<>();

        map.forEach((key, value) -> {
            Object filtered = filterValue(value);
            if (filtered != null) {
                result.put(key, filtered);
            }
        });

        return result;
    }

    public List<Object> filterList(List<?> list) {
        List<Object> result = new ArrayList<>();

        for (Object item : list) {
            Object filtered = filterValue(item);
            if (filtered != null) {
                result.add(filtered);
            }
        }

        return result;
    }

    public Object filterValue(Object value) {
        if (isEmpty(value)) return null;

        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> filtered = filterMap((Map<String, Object>) map);
            return filtered.isEmpty() ? null : filtered;
        } else if (value instanceof List<?> list) {
            List<Object> filtered = filterList(list);
            return filtered.isEmpty() ? null : filtered;
        }

        return value;
    }

    public String cleanForXMLName(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        String cleaned = input.replaceAll("[^a-zA-Z0-9]", "");

        if (!cleaned.isEmpty() && Character.isDigit(cleaned.charAt(0))) {
            cleaned = "n" + cleaned;
        }

        return cleaned;
    }

    public boolean isValidXMLNameStart(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }

        if (!Character.isLetter(name.charAt(0))) {
            return false;
        }

        for (char c : name.toCharArray()) {
            if (!Character.isLetterOrDigit(c)) {
                return false;
            }
        }

        return true;
    }

    public boolean isValidAgendaValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        value = removeTrailingSlash(value.trim());

        if (value.matches("^(\\d+)$")) {
            return true;
        }

        if (value.matches("^A(\\d+)$")) {
            return true;
        }

        return value.matches("^https://.*?/agenda/A(\\d+)$");
    }

    public String transformAgendaValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return value;
        }
        value = removeTrailingSlash(value.trim());

        if (value.matches("^(\\d+)$")) {
            return "https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/A" + value;
        }

        if (value.matches("^A(\\d+)$")) {
            return "https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/" + value;
        }

        if (value.matches("^https://.*?/agenda/A(\\d+)$")) {
            String agendaCode = value.replaceAll("^https://.*?/agenda/(A\\d+)$", "$1");
            return "https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/" + agendaCode;
        }

        return value;
    }

    public boolean isValidAISValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        value = removeTrailingSlash(value.trim());

        if (value.matches("^(\\d+)$")) {
            return true;
        }

        return value.matches("^https://.*?/isvs/(\\d+)$");
    }

    public String transformAISValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return value;
        }
        value = removeTrailingSlash(value.trim());

        if (value.matches("^(\\d+)$")) {
            return "https://rpp-opendata.egon.gov.cz/odrpp/zdroj/isvs/" + value;
        }

        if (value.matches("^https://.*?/isvs/(\\d+)$")) {
            String isvsCode = value.replaceAll("^https://.*?/isvs/(\\d+)$", "$1");
            return "https://rpp-opendata.egon.gov.cz/odrpp/zdroj/isvs/" + isvsCode;
        }

        return value;
    }

    public boolean containsEliPattern(String provision) {
        return provision.matches(".*[/\\\\]eli[/\\\\]cz[/\\\\].*");
    }

    public String extractEliPart(String provision) {
        String pattern = ".*?([/\\\\]eli[/\\\\]cz[/\\\\].*)";
        java.util.regex.Pattern regex = java.util.regex.Pattern.compile(pattern);
        java.util.regex.Matcher matcher = regex.matcher(provision);

        if (matcher.find()) {
            String eliPart = matcher.group(1);
            eliPart = eliPart.replace('\\', '/');
            if (eliPart.startsWith("/")) {
                eliPart = eliPart.substring(1);
            }
            return removeTrailingSlash(eliPart);
        }

        return null;
    }

    public static boolean isValidIRI(String iri) {
        if (iri == null || iri.trim().isEmpty()) {
            return false;
        }

        String trimmed = iri.trim();

        if (containsInvalidPatterns(trimmed)) {
            return false;
        }

        if (!hasValidIRIStructure(trimmed)) {
            return false;
        }

        return isValidIRIPattern(trimmed);
    }

    private static boolean containsInvalidPatterns(String iri) {
        String lower = iri.toLowerCase();

        return lower.contains(" text") ||
                lower.startsWith("ne-") ||
                lower.equals("invalid") ||
                lower.equals("n/a") ||
                lower.equals("tbd") ||
                lower.equals("todo") ||
                iri.contains(" ") ||
                iri.contains("\t") ||
                iri.contains("\n") ||
                iri.contains("\r");
    }

    private static boolean hasValidIRIStructure(String iri) {
        if (!iri.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) {
            return false;
        }

        if (iri.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
            String afterScheme = iri.substring(iri.indexOf("://") + 3);
            return !afterScheme.isEmpty();
        }

        return true;
    }

    private static boolean isValidIRIPattern(String iri) {
        if (!iri.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) {
            return false;
        }

        if (iri.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
            String afterScheme = iri.substring(iri.indexOf("://") + 3);

            if (afterScheme.isEmpty()) {
                return false;
            }

            return !afterScheme.contains(" ") &&
                    !afterScheme.contains("\t") &&
                    !afterScheme.contains("\n") &&
                    !afterScheme.contains("\r") &&
                    !afterScheme.contains("<") &&
                    !afterScheme.contains(">") &&
                    !afterScheme.contains("\"") &&
                    !afterScheme.contains("{") &&
                    !afterScheme.contains("}") &&
                    !afterScheme.contains("|") &&
                    !afterScheme.contains("\\") &&
                    !afterScheme.contains("^") &&
                    !afterScheme.contains("`");
        }

        return true;
    }

    public boolean isBooleanValue(String value) {
        if (value == null) return false;
        String normalized = value.trim().toLowerCase();
        return normalized.equals("true") || normalized.equals("false") ||
                normalized.equals("ano") || normalized.equals("ne") ||
                normalized.equals("yes") || normalized.equals("no");
    }

    public Boolean normalizeCzechBoolean(String value) {
        if (value == null) return null;
        String normalized = value.trim().toLowerCase();
        switch (normalized) {
            case "true", "ano", "yes" -> { return true; }
            case "false", "ne", "no" -> { return false; }
            default -> { return null; }
        }
    }

    public String cleanBooleanValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }

        String cleaned = value.trim();

        String normalized = cleaned.toLowerCase();
        if ("true".equals(normalized) || "ano".equals(normalized) || "yes".equals(normalized)) {
            return "true";
        } else if ("false".equals(normalized) || "ne".equals(normalized) || "no".equals(normalized)) {
            return "false";
        }

        return cleaned;
    }

    public String cleanProvisionValue(String value) {
        if (value == null) {
            return null;
        }

        String cleaned = value.trim();

        if (cleaned.isEmpty() ||
                "null".equalsIgnoreCase(cleaned) ||
                "n/a".equalsIgnoreCase(cleaned) ||
                "není".equalsIgnoreCase(cleaned) ||
                "none".equalsIgnoreCase(cleaned)) {
            return null;
        }

        return cleaned;
    }

    public String extractNamespace(String ontologyIRI) {
        Pattern pattern = Pattern.compile("(https://slovník\\.gov\\.cz/[^/]+/[^/]+)");
        Matcher matcher = pattern.matcher(ontologyIRI);

        if (matcher.find()) {
            return matcher.group(1);
        }

        if (ontologyIRI.endsWith("/")) {
            ontologyIRI = ontologyIRI.substring(0, ontologyIRI.length() - 1);
        }

        int lastSlash = ontologyIRI.lastIndexOf('/');
        if (lastSlash > SGOV_NAMESPACE.length()) {
            return ontologyIRI.substring(0, lastSlash);
        }

        return ontologyIRI;
    }

    public String extractNameFromIRI(String iri) {
        if (iri == null) return null;

        int lastSlash = iri.lastIndexOf('/');
        int lastHash = iri.lastIndexOf('#');
        int lastSeparator = Math.max(lastSlash, lastHash);

        if (lastSeparator >= 0 && lastSeparator < iri.length() - 1) {
            return iri.substring(lastSeparator + 1);
        }

        return iri;
    }

    public boolean isOFNBaseSchemaElement(String uri) {
        if (!uri.startsWith(DEFAULT_NS)) {
            return false;
        }

        String localName = uri.substring(DEFAULT_NS.length());

        Set<String> baseSchemaClasses = Set.of(
                POJEM,
                TRIDA,
                VLASTNOST,
                VZTAH,
                TSP,
                TOP,
                VEREJNY_UDAJ,
                NEVEREJNY_UDAJ
        );

        Set<String> baseSchemaProperties = Set.of(
                NAZEV,
                ALTERNATIVNI_NAZEV,
                POPIS,
                DEFINICE,
                DEFINUJICI_USTANOVENI,
                SOUVISEJICI_USTANOVENI,
                DEFINUJICI_NELEGISLATIVNI_ZDROJ,
                SOUVISEJICI_NELEGISLATIVNI_ZDROJ,
                JE_PPDF,
                AGENDA,
                AIS,
                USTANOVENI_NEVEREJNOST,
                DEFINICNI_OBOR,
                OBOR_HODNOT,
                NADRAZENA_TRIDA,
                ZPUSOB_SDILENI,
                ZPUSOB_ZISKANI,
                TYP_OBSAHU,
                EKVIVALENTNI_POJEM
        );

        boolean isBaseElement = baseSchemaClasses.contains(localName) || baseSchemaProperties.contains(localName);

        if (isBaseElement) {
            log.debug("Filtering out base schema element: {}", uri);
        }

        return isBaseElement;
    }

    public URL validateUrl(String urlString, Set<String> allowedProtocols) throws ConversionException {
        if (urlString == null || urlString.trim().isEmpty()) {
            throw new IllegalArgumentException("URL nemůže být prázdná.");
        }

        try {
            URL url = new URL(urlString.trim());

            if (!allowedProtocols.contains(url.getProtocol().toLowerCase())) {
                throw new IllegalArgumentException("Protokol není povolen: " + url.getProtocol());
            }

            return url;
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Neplatný formát URL: " + e.getMessage());
        }
    }

    public String extractFilenameFromUrl(URL url) {
        String path = url.getPath();
        if (path == null || path.isEmpty() || path.equals("/")) {
            return "downloaded-file";
        }

        String filename = path.substring(path.lastIndexOf('/') + 1);
        if (filename.isEmpty()) {
            return "downloaded-file";
        }

        int queryIndex = filename.indexOf('?');
        if (queryIndex > 0) {
            filename = filename.substring(0, queryIndex);
        }

        return filename;
    }

    /** The response's Content-Type, or the type guessed from the filename when the response has none. */
    public String extractContentType(String contentTypeHeader, String filename) {
        return contentTypeHeader != null && !contentTypeHeader.isBlank()
                ? contentTypeHeader
                : guessContentTypeFromFilename(filename);
    }

    /**
     * True for any address a server-side download must not reach: loopback, wildcard, private (RFC 1918 and
     * IPv6 ULA fc00::/7), link-local (incl. cloud metadata 169.254.169.254), multicast, CGNAT 100.64.0.0/10
     * 0.0.0.0/8, 240.0.0.0/4 (reserved, broadcast), ::/96 and NAT64 64:ff9b::/96. IPv4-mapped IPv6 addresses are already returned by the JDK as {@link Inet4Address}.
     */
    /** ::/96, IPv4-compatible IPv6 (deprecated) and the unspecified/loopback addresses. */
    private static final byte[] IPV4_COMPATIBLE_PREFIX = new byte[12];
    /** 64:ff9b::/96, NAT64: an embedded IPv4 address may be internal. */
    private static final byte[] NAT64_PREFIX = {0, 0x64, (byte) 0xff, (byte) 0x9b, 0, 0, 0, 0, 0, 0, 0, 0};
    /** Azure's platform endpoint (WireServer): in a public range, reachable from every Azure host. */
    private static final byte[] AZURE_PLATFORM = {(byte) 168, 63, (byte) 129, 16};

    private static boolean hasPrefix(byte[] address, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (address[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    public boolean isNonPublicAddress(InetAddress address) {
        if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            return first == 0 || first >= 240 || (first == 100 && second >= 64 && second <= 127)
                    || Arrays.equals(b, AZURE_PLATFORM);
        }
        if (address instanceof Inet6Address) {
            return (b[0] & 0xFE) == 0xFC || hasPrefix(b, IPV4_COMPATIBLE_PREFIX) || hasPrefix(b, NAT64_PREFIX);
        }
        return false;
    }

    private String guessContentTypeFromFilename(String filename) {
        if (!filename.endsWith(".ttl")) {
            throw new UnsupportedFormatException("Nepodporovaný typ souboru: " + filename);
        }
        return "text/turtle";
    }

    public boolean isValidSource(String source) {
        if (source == null || source.trim().isEmpty()) {
            return false;
        }

        source = source.trim();

        if (source.length() < 3) {
            return false;
        }

        return !source.matches("^[^a-zA-Z0-9]*$");
    }
}
