package com.dia.utility;

import com.dia.exception.UnsupportedFormatException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Branch-focused tests for {@link UtilityMethods}, complementing {@link UtilityMethodsUnitTest}.
 */
class UtilityMethodsBranchTest {

    private static InetAddress ip(String literal) throws UnknownHostException {
        // Literal addresses are parsed without any DNS lookup.
        return InetAddress.getByName(literal);
    }

    @Nested
    class NonPublicAddresses {

        @ParameterizedTest
        @ValueSource(strings = {
                "127.0.0.1",        // loopback
                "0.0.0.0",          // wildcard
                "169.254.169.254",  // link-local / cloud metadata
                "10.1.2.3",         // RFC 1918
                "192.168.1.1",      // RFC 1918
                "224.0.0.1",        // multicast
                "0.1.2.3",          // 0.0.0.0/8
                "240.0.0.1",        // reserved
                "255.255.255.255",  // broadcast
                "100.64.0.1",       // CGNAT lower bound
                "100.127.255.254",  // CGNAT upper bound
                "168.63.129.16",    // Azure WireServer
                "::1",              // IPv6 loopback
                "::",               // IPv6 unspecified
                "fe80::1",          // IPv6 link-local
                "fec0::1",          // IPv6 site-local (deprecated)
                "ff02::1",          // IPv6 multicast
                "fd12:3456::1",     // ULA fd00::/8
                "fc00::1",          // ULA fc00::/8
                "::1.2.3.4",        // IPv4-compatible ::/96
                "64:ff9b::a00:1"    // NAT64 embedding 10.0.0.1
        })
        void nonPublicAddressesAreRejected(String literal) throws Exception {
            assertThat(UtilityMethods.isNonPublicAddress(ip(literal))).isTrue();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "8.8.8.8",
                "100.63.255.255",   // just below CGNAT
                "100.128.0.1",      // just above CGNAT
                "99.64.0.1",        // second octet in CGNAT range, first octet not 100
                "168.63.129.17",    // neighbour of the Azure endpoint
                "223.255.255.254",  // highest unicast below multicast
                "2001:4860:4860::8888",
                "64:ff9c::1",       // differs from NAT64 prefix
                "fe00::1"           // (b[0] & 0xFE) == 0xFE, not ULA
        })
        void publicAddressesAreAccepted(String literal) throws Exception {
            assertThat(UtilityMethods.isNonPublicAddress(ip(literal))).isFalse();
        }

        @Test
        void ipv4MappedIpv6IsTreatedAsIpv4() throws Exception {
            assertThat(UtilityMethods.isNonPublicAddress(ip("::ffff:10.0.0.1"))).isTrue();
            assertThat(UtilityMethods.isNonPublicAddress(ip("::ffff:8.8.8.8"))).isFalse();
        }
    }

    @Nested
    class UrlHandling {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        void validateUrlRejectsBlank(String url) {
            assertThatThrownBy(() -> UtilityMethods.validateUrl(url, Set.of("https")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("prázdná");
        }

        @Test
        void validateUrlRejectsDisallowedProtocol() {
            assertThatThrownBy(() -> UtilityMethods.validateUrl("ftp://example.org/a.ttl", Set.of("https", "http")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Protokol není povolen: ftp");
        }

        @Test
        void validateUrlRejectsMalformed() {
            assertThatThrownBy(() -> UtilityMethods.validateUrl("no-protocol-here", Set.of("https")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Neplatný formát URL");
        }

        @Test
        void validateUrlAcceptsAllowedProtocolAndTrims() throws Exception {
            URL url = UtilityMethods.validateUrl("  https://example.org/data.ttl  ", Set.of("https"));
            assertThat(url.getHost()).isEqualTo("example.org");
            assertThat(url.getPath()).isEqualTo("/data.ttl");
        }

        @ParameterizedTest
        @CsvSource({
                "https://example.org,downloaded-file",
                "https://example.org/,downloaded-file",
                "https://example.org/dir/,downloaded-file",
                "https://example.org/dir/model.ttl,model.ttl",
                "https://example.org/dir/model.ttl?x=1,model.ttl"
        })
        void extractFilenameFromUrl(String url, String expected) throws Exception {
            assertThat(UtilityMethods.extractFilenameFromUrl(new URL(url))).isEqualTo(expected);
        }

        @Test
        void extractContentTypePrefersHeader() {
            assertThat(UtilityMethods.extractContentType("application/rdf+xml", "x.bin"))
                    .isEqualTo("application/rdf+xml");
        }

        @Test
        void extractContentTypeGuessesTurtleFromFilename() {
            assertThat(UtilityMethods.extractContentType(null, "model.ttl")).isEqualTo("text/turtle");
            assertThat(UtilityMethods.extractContentType("  ", "model.ttl")).isEqualTo("text/turtle");
        }

        @Test
        void extractContentTypeRejectsUnknownExtensionWithoutHeader() {
            assertThatThrownBy(() -> UtilityMethods.extractContentType("", "model.xml"))
                    .isInstanceOf(UnsupportedFormatException.class)
                    .hasMessageContaining("model.xml");
        }

        @ParameterizedTest
        @CsvSource({
                "https://example.org/x,true",
                "mailto:someone@example.org,false",
                "relative/path,false",
                "'ht tp://bad',false"
        })
        void isValidUrl(String url, boolean expected) {
            assertThat(UtilityMethods.isValidUrl(url)).isEqualTo(expected);
        }
    }

    @Nested
    class IriValidation {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {
                "   ",
                "ne-existuje",
                "INVALID",
                "n/a",
                "TBD",
                "todo",
                "http://example.org/some text",
                "http://example.org/a\tb",
                "http://example.org/a\nb",
                "http://example.org/a\rb",
                "1http://example.org",
                "no-scheme-here",
                "http://",
                "http://example.org/a<b",
                "http://example.org/a>b",
                "http://example.org/a\"b",
                "http://example.org/a{b",
                "http://example.org/a}b",
                "http://example.org/a|b",
                "http://example.org/a\\b",
                "http://example.org/a^b",
                "http://example.org/a`b"
        })
        void invalidIris(String iri) {
            assertThat(UtilityMethods.isValidIRI(iri)).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "https://slovník.gov.cz/pojem/x",
                "  http://example.org/a  ",
                "urn:isbn:0451450523",
                "mailto:a@b.cz"
        })
        void validIris(String iri) {
            assertThat(UtilityMethods.isValidIRI(iri)).isTrue();
        }
    }

    @Nested
    class AgendaAndAis {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"  ", "B12", "https://example.org/agenda/X1", "http://x/agenda/A1"})
        void invalidAgenda(String value) {
            assertThat(UtilityMethods.isValidAgendaValue(value)).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {"123", " A123 ", "https://example.org/agenda/A42/"})
        void validAgenda(String value) {
            assertThat(UtilityMethods.isValidAgendaValue(value)).isTrue();
        }

        @ParameterizedTest
        @CsvSource({
                "123,https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/A123",
                "A7,https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/A7",
                "https://other.host/x/agenda/A99/,https://rpp-opendata.egon.gov.cz/odrpp/zdroj/agenda/A99",
                "something else,something else"
        })
        void transformAgenda(String in, String expected) {
            assertThat(UtilityMethods.transformAgendaValue(in)).isEqualTo(expected);
        }

        @Test
        void transformAgendaKeepsBlankAsIs() {
            assertThat(UtilityMethods.transformAgendaValue(null)).isNull();
            assertThat(UtilityMethods.transformAgendaValue("  ")).isEqualTo("  ");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" ", "A12", "https://x/isvs/abc"})
        void invalidAis(String value) {
            assertThat(UtilityMethods.isValidAISValue(value)).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {"42", "https://x.cz/zdroj/isvs/42/"})
        void validAis(String value) {
            assertThat(UtilityMethods.isValidAISValue(value)).isTrue();
        }

        @ParameterizedTest
        @CsvSource({
                "42,https://rpp-opendata.egon.gov.cz/odrpp/zdroj/isvs/42",
                "https://x.cz/zdroj/isvs/77/,https://rpp-opendata.egon.gov.cz/odrpp/zdroj/isvs/77",
                "nope,nope"
        })
        void transformAis(String in, String expected) {
            assertThat(UtilityMethods.transformAISValue(in)).isEqualTo(expected);
        }

        @Test
        void transformAisKeepsBlankAsIs() {
            assertThat(UtilityMethods.transformAISValue(null)).isNull();
            assertThat(UtilityMethods.transformAISValue("")).isEmpty();
        }
    }

    @Nested
    class Eli {

        @Test
        void extractsEliPartFromUrlAndDropsTrailingSlash() {
            String provision = "https://www.e-sbirka.cz/eli/cz/sb/2009/111/2024-01-01/dokument/norma/par_2/";
            assertThat(UtilityMethods.containsEliPattern(provision)).isTrue();
            assertThat(UtilityMethods.extractEliPart(provision))
                    .isEqualTo("eli/cz/sb/2009/111/2024-01-01/dokument/norma/par_2");
        }

        @Test
        void extractsEliPartWithBackslashes() {
            String provision = "C:\\eli\\cz\\sb\\2009\\111";
            assertThat(UtilityMethods.containsEliPattern(provision)).isTrue();
            assertThat(UtilityMethods.extractEliPart(provision)).isEqualTo("eli/cz/sb/2009/111");
        }

        @Test
        void noEliPart() {
            assertThat(UtilityMethods.containsEliPattern("zákon 111/2009 Sb.")).isFalse();
            assertThat(UtilityMethods.extractEliPart("zákon 111/2009 Sb.")).isNull();
        }
    }

    @Nested
    class Filtering {

        @Test
        void filterMapDropsEmptyValuesRecursively() {
            Map<String, Object> inner = new LinkedHashMap<>();
            inner.put("blank", "");
            inner.put("emptyList", List.of());

            Map<String, Object> keptInner = new LinkedHashMap<>();
            keptInner.put("k", "v");
            keptInner.put("n", null);

            List<Object> mixed = new ArrayList<>();
            mixed.add("");
            mixed.add("x");
            mixed.add(new LinkedHashMap<>());
            mixed.add(List.of(""));

            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", "value");
            map.put("nullValue", null);
            map.put("emptyNested", inner);
            map.put("keptNested", keptInner);
            map.put("allEmptyList", new ArrayList<>(List.of("", new ArrayList<>())));
            map.put("mixed", mixed);
            map.put("number", 0);

            Map<String, Object> result = UtilityMethods.filterMap(map);

            assertThat(result).containsOnlyKeys("name", "keptNested", "mixed", "number");
            assertThat(result.get("keptNested")).isEqualTo(Map.of("k", "v"));
            assertThat(result.get("mixed")).isEqualTo(List.of("x"));
            assertThat(result.get("number")).isEqualTo(0);
        }

        @Test
        void filterValueReturnsScalarUnchangedAndEmptyAsNull() {
            assertThat(UtilityMethods.filterValue("a")).isEqualTo("a");
            assertThat(UtilityMethods.filterValue(null)).isNull();
            assertThat(UtilityMethods.filterValue("")).isNull();
            assertThat(UtilityMethods.filterValue(Map.of())).isNull();
        }
    }

    @Nested
    class SmallHelpers {

        @ParameterizedTest
        @CsvSource({
                "'',''",
                "123abc,n123abc",
                "'a b-c!',abc",
                "'!!!',''"
        })
        void cleanForXmlName(String in, String expected) {
            assertThat(UtilityMethods.cleanForXMLName(in)).isEqualTo(expected);
        }

        @Test
        void cleanForXmlNameNull() {
            assertThat(UtilityMethods.cleanForXMLName(null)).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({
                "abc1,true",
                "1abc,false",
                "ab-c,false",
                "'',false"
        })
        void isValidXmlNameStart(String in, boolean expected) {
            assertThat(UtilityMethods.isValidXMLNameStart(in)).isEqualTo(expected);
        }

        @Test
        void isValidXmlNameStartNull() {
            assertThat(UtilityMethods.isValidXMLNameStart(null)).isFalse();
        }

        @ParameterizedTest
        @CsvSource({
                "https://example.org/ns,https://example.org/ns/",
                "https://example.org/ns/,https://example.org/ns/",
                "https://example.org/ns#,https://example.org/ns#"
        })
        void ensureNamespaceEndsWithDelimiter(String in, String expected) {
            assertThat(UtilityMethods.ensureNamespaceEndsWithDelimiter(in)).isEqualTo(expected);
        }

        @Test
        void removeTrailingSlash() {
            assertThat(UtilityMethods.removeTrailingSlash(null)).isNull();
            assertThat(UtilityMethods.removeTrailingSlash("https://x.cz/a//")).isEqualTo("https://x.cz/a");
            assertThat(UtilityMethods.removeTrailingSlash("https://")).isEqualTo("https://");
            assertThat(UtilityMethods.removeTrailingSlash("https:///")).isEqualTo("https://");
            assertThat(UtilityMethods.removeTrailingSlash("abc")).isEqualTo("abc");
        }

        @Test
        void looksLikeId() {
            assertThat(UtilityMethods.looksLikeId(null)).isFalse();
            assertThat(UtilityMethods.looksLikeId("id-0123abcd-rest")).isTrue();
            assertThat(UtilityMethods.looksLikeId("01234567-89ab-cdef-0123-456789abcdef")).isTrue();
            assertThat(UtilityMethods.looksLikeId("Osoba")).isFalse();
        }

        @Test
        void sanitizeForIri() {
            assertThat(UtilityMethods.sanitizeForIRI(null)).isEqualTo("unnamed");
            assertThat(UtilityMethods.sanitizeForIRI("")).isEqualTo("unnamed");
            assertThat(UtilityMethods.sanitizeForIRI("!!!")).isEqualTo("unnamed");
            assertThat(UtilityMethods.sanitizeForIRI("-Řidič  Vozidla!")).isEqualTo("řidič-vozidla");
        }

        @ParameterizedTest
        @CsvSource({
                "' TRUE ',true", "ano,true", "Yes,true",
                "false,false", "NE,false", "no,false"
        })
        void normalizeCzechBoolean(String in, boolean expected) {
            assertThat(UtilityMethods.normalizeCzechBoolean(in)).isEqualTo(expected);
            assertThat(UtilityMethods.isBooleanValue(in)).isTrue();
        }

        @Test
        void normalizeCzechBooleanUnknown() {
            assertThat(UtilityMethods.normalizeCzechBoolean(null)).isNull();
            assertThat(UtilityMethods.normalizeCzechBoolean("možná")).isNull();
            assertThat(UtilityMethods.isBooleanValue(null)).isFalse();
            assertThat(UtilityMethods.isBooleanValue("možná")).isFalse();
        }

        @ParameterizedTest
        @CsvSource({
                "' Ano ',true", "TRUE,true", "yes,true",
                "ne,false", "False,false", "NO,false",
                "' jiné ',jiné"
        })
        void cleanBooleanValue(String in, String expected) {
            assertThat(UtilityMethods.cleanBooleanValue(in)).isEqualTo(expected);
        }

        @Test
        void cleanBooleanValueBlank() {
            assertThat(UtilityMethods.cleanBooleanValue(null)).isNull();
            assertThat(UtilityMethods.cleanBooleanValue("  ")).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "  ", "null", "NULL", "n/a", "N/A", "není", "NENÍ", "none", "None"})
        void cleanProvisionValueTreatsPlaceholdersAsMissing(String in) {
            assertThat(UtilityMethods.cleanProvisionValue(in)).isNull();
        }

        @Test
        void cleanProvisionValueKeepsRealValue() {
            assertThat(UtilityMethods.cleanProvisionValue(null)).isNull();
            assertThat(UtilityMethods.cleanProvisionValue("  §5 odst. 1 ")).isEqualTo("§5 odst. 1");
        }

        @ParameterizedTest
        @CsvSource({
                "https://slovník.gov.cz/legislativní/sbírka/111/2009/pojem/osoba,https://slovník.gov.cz/legislativní/sbírka",
                "https://example.org/vocab/term/,https://example.org/vocab",
                "http://x.org/a,http://x.org/a"
        })
        void extractNamespace(String in, String expected) {
            assertThat(UtilityMethods.extractNamespace(in)).isEqualTo(expected);
        }

        @ParameterizedTest
        @CsvSource({
                "https://x.org/a/b,b",
                "https://x.org/a#frag,frag",
                "https://x.org/a/,https://x.org/a/",
                "plain,plain"
        })
        void extractNameFromIri(String in, String expected) {
            assertThat(UtilityMethods.extractNameFromIRI(in)).isEqualTo(expected);
        }

        @Test
        void extractNameFromIriNull() {
            assertThat(UtilityMethods.extractNameFromIRI(null)).isNull();
        }

        @ParameterizedTest
        @CsvSource({
                "https://slovník.gov.cz/pojem,true",
                "https://slovník.gov.cz/třída,true",
                "https://slovník.gov.cz/název,true",
                "https://slovník.gov.cz/definice,true",
                "https://slovník.gov.cz/osoba,false",
                "https://example.org/pojem,false"
        })
        void isOfnBaseSchemaElement(String uri, boolean expected) {
            assertThat(UtilityMethods.isOFNBaseSchemaElement(uri)).isEqualTo(expected);
        }

        @ParameterizedTest
        @CsvSource({
                "'',false",
                "'   ',false",
                "ab,false",
                "' ab ',false",
                "'!!!-',false",
                "Zákon č. 1,true",
                "123,true"
        })
        void isValidSource(String in, boolean expected) {
            assertThat(UtilityMethods.isValidSource(in)).isEqualTo(expected);
        }

        @Test
        void isValidSourceNull() {
            assertThat(UtilityMethods.isValidSource(null)).isFalse();
        }
    }
}
