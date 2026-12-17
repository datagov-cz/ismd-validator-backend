package com.dia.ofn;

import com.dia.ofn.OfnContextIndex.Term;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayDeque;
import java.util.Deque;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OfnContextIndexBranchTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** A small context: overlapping prefixes, a type term, a nested term and no id/type aliases. */
    private static final OfnContextIndex INDEX = index("""
            {"@context": {
              "@version": 1.1,
              "exa": "https://example.org/a/",
              "ex": "https://example.org/",
              "h": "https://example.org/hash#",
              "název": {"@id": "ex:name", "@container": "@language"},
              "Věc": {"@id": "ex:Thing"},
              "": {"@id": "ex:empty"},
              "obsah": {"@context": {"url": {"@type": "xsd:anyURI"}}},
              "značka": "ex:tag"
            }}
            """);

    @Test
    void documentWithoutContextObject_isRejected() {
        JsonNode noContext = read("{\"@context\": \"https://example.org/kontext.jsonld\"}");

        assertThatThrownBy(() -> new OfnContextIndex(noContext))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("@context");
    }

    @Test
    void prefixes_areTextValuesEndingWithSlashOrHash_otherTextIsATerm() {
        assertThat(INDEX.prefixes()).containsOnlyKeys("exa", "ex", "h");
        assertThat(INDEX.allTerms().get("značka").id()).isEqualTo("ex:tag");
        assertThat(INDEX.allTerms()).doesNotContainKey("@version");
    }

    @Test
    void aliases_defaultToTheKeywords_whenTheContextDefinesNone() {
        assertThat(INDEX.idAlias()).isEqualTo("@id");
        assertThat(INDEX.typeAlias()).isEqualTo("@type");
    }

    @Test
    void term_withoutId_hasNullId_andTypeContainerReverse() {
        Term content = INDEX.allTerms().get("obsah");

        assertThat(content.id()).isNull();
        assertThat(content.type()).isNull();
        assertThat(content.container()).isNull();
        assertThat(content.isReverse()).isFalse();
        assertThat(content.nested()).isNotNull();
        assertThat(INDEX.allTerms().get("obsah/url").type()).isEqualTo("xsd:anyURI");
        assertThat(INDEX.allTerms().get("název").nested()).isNull();
    }

    @Test
    void typeTerms_areTheCapitalisedOnes() {
        assertThat(INDEX.allTerms().get("Věc").isNotTypeTerm()).isFalse();
        assertThat(INDEX.allTerms().get("název").isNotTypeTerm()).isTrue();
        assertThat(INDEX.allTerms().get("").isNotTypeTerm()).isTrue();
    }

    @Test
    void resolve_findsTheInnermostScopeFirst_andNothingForUnknownNames() {
        Deque<OfnContextIndex.Scope> scopes = new ArrayDeque<>();
        scopes.push(INDEX.root());
        scopes.push(INDEX.allTerms().get("obsah").nested());

        assertThat(OfnContextIndex.resolve(scopes, "url")).map(Term::path).contains("obsah/url");
        assertThat(OfnContextIndex.resolve(scopes, "název")).map(Term::path).contains("název");
        assertThat(OfnContextIndex.resolve(scopes, "neznámé")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "https://example.org/a/b, exa:b",
            "https://example.org/b, ex:b",
            "https://example.org/hash#x, h:x",
            "https://example.org/, https://example.org/",
            "https://example.org/a/, ex:a/",
            "https://other.org/x, https://other.org/x",
    })
    void compactIri_usesTheLongestMatchingPrefix(String iri, String expected) {
        assertThat(INDEX.compactIri(iri)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "exa:b, https://example.org/a/b",
            "neznámý:b, neznámý:b",
            "https://example.org/x, https://example.org/x",
            "http://example.org/x, http://example.org/x",
            ":b, :b",
            "bez-dvojtečky, bez-dvojtečky",
    })
    void expandIri_expandsOnlyKnownPrefixes(String value, String expected) {
        assertThat(INDEX.expandIri(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ex:b", "https://example.org/b", "http://example.org/b"})
    void iriOrKnownCurie_accepts(String value) {
        assertThat(INDEX.isIriOrKnownCurie(value)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"bez-dvojtečky", ":b", "neznámý:b", "ex:a b", "https://example.org/a b"})
    void iriOrKnownCurie_rejects(String value) {
        assertThat(INDEX.isIriOrKnownCurie(value)).isFalse();
    }

    private static OfnContextIndex index(String json) {
        return new OfnContextIndex(read(json));
    }

    private static JsonNode read(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
