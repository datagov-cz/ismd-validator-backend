package com.dia.utility;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.dia.constants.VocabularyConstants.DEFAULT_NS;
import static com.dia.constants.VocabularyConstants.GLOBAL_SHACL_BASE_URI;
import static com.dia.constants.VocabularyConstants.LOCAL_SHACL_BASE_URI;
import static org.assertj.core.api.Assertions.assertThat;

class URIGeneratorBranchTest {

    private URIGenerator generator;

    @BeforeEach
    void setUp() {
        generator = new URIGenerator();
    }

    @Test
    void defaultsToDefaultNamespace() {
        assertThat(generator.getEffectiveNamespace()).isEqualTo(DEFAULT_NS);
        assertThat(generator.getVocabularyName()).isNull();
    }

    // --- concept URIs ---

    @Test
    void conceptFromNameWithoutVocabulary() {
        assertThat(generator.generateConceptURI("Řidič Vozidla", null))
                .isEqualTo("https://slovník.gov.cz/pojem/řidič-vozidla");
    }

    @Test
    void conceptFromNameWithVocabularyAndNamespaceWithoutSlash() {
        generator.setEffectiveNamespace("https://example.org/ns");
        generator.setVocabularyName("Můj Slovník");

        assertThat(generator.generateConceptURI("Osoba", "   "))
                .isEqualTo("https://example.org/ns/můj-slovník/pojem/osoba");
    }

    @Test
    void blankVocabularyNameIsIgnored() {
        generator.setVocabularyName("  ");

        assertThat(generator.generateConceptURI("Osoba", ""))
                .isEqualTo("https://slovník.gov.cz/pojem/osoba");
    }

    @Test
    void conceptIdentifierThatIsAlreadyConceptIriIsKept() {
        assertThat(generator.generateConceptURI("ignored", " https://other.org/slovnik/pojem/osoba/ "))
                .isEqualTo("https://other.org/slovnik/pojem/osoba");
    }

    @Test
    void conceptIdentifierIriWithoutPojemIsRebasedOnLastSegment() {
        generator.setVocabularyName("slovnik");

        assertThat(generator.generateConceptURI("ignored", "https://other.org/things/osoba"))
                .isEqualTo("https://slovník.gov.cz/slovnik/pojem/osoba");
    }

    @Test
    void conceptIdentifierIriWithoutSlashIsUsedWhole() {
        assertThat(generator.generateConceptURI("ignored", "urn:osoba"))
                .isEqualTo("https://slovník.gov.cz/pojem/urn:osoba");
    }

    @Test
    void conceptIdentifierThatIsNotIriIsSanitized() {
        assertThat(generator.generateConceptURI("ignored", "Fyzická Osoba"))
                .isEqualTo("https://slovník.gov.cz/pojem/fyzická-osoba");
    }

    // --- vocabulary URIs ---

    @Test
    void vocabularyIdentifierIriIsReturnedWithoutTrailingSlash() {
        assertThat(generator.generateVocabularyURI("ignored", "https://example.org/slovnik/"))
                .isEqualTo("https://example.org/slovnik");
    }

    @Test
    void vocabularyIdentifierNonIriIsSanitizedUnderNamespace() {
        assertThat(generator.generateVocabularyURI("ignored", "Můj Slovník"))
                .isEqualTo("https://slovník.gov.cz/můj-slovník");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void vocabularyWithoutNameOrIdentifierIsNamespace(String name) {
        generator.setEffectiveNamespace("https://example.org/ns/");

        assertThat(generator.generateVocabularyURI(name, null)).isEqualTo("https://example.org/ns/");
    }

    @Test
    void vocabularyFromNameUnderNamespaceWithoutSlash() {
        generator.setEffectiveNamespace("https://example.org/ns");

        assertThat(generator.generateVocabularyURI("Slovník A", "")).isEqualTo("https://example.org/ns/slovník-a");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void vocabularyFromGivenNamespaceWithoutNameIsEffectiveNamespace(String name) {
        assertThat(generator.generateVocabularyURIFromGivenNamespace(name, "https://x.org/")).isEqualTo(DEFAULT_NS);
    }

    @ParameterizedTest
    @CsvSource({
            "https://x.org/base/,https://x.org/base/slovník-a",
            "https://x.org/base,https://x.org/base/slovník-a"
    })
    void vocabularyFromGivenNamespace(String namespace, String expected) {
        assertThat(generator.generateVocabularyURIFromGivenNamespace("Slovník A", namespace)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void vocabularyFromGivenNamespaceFallsBackToEffectiveNamespace(String namespace) {
        generator.setEffectiveNamespace("https://example.org/ns");

        assertThat(generator.generateVocabularyURIFromGivenNamespace("Slovník", namespace))
                .isEqualTo("https://example.org/ns/slovník");
    }

    // --- rule IRIs ---

    @Test
    void ruleIriIsKebabCaseUnderLocalOrGlobalBase() {
        assertThat(generator.generateRuleIRI("Název Musí Existovat", true))
                .isEqualTo(LOCAL_SHACL_BASE_URI + "název-musí-existovat");
        assertThat(generator.generateRuleIRI("povinny_nazev", false))
                .isEqualTo(GLOBAL_SHACL_BASE_URI + "povinny_nazev");
    }

    @Test
    void ruleIriForMissingNameUsesSanitizerFallback() {
        assertThat(generator.generateRuleIRI(null, false)).isEqualTo(GLOBAL_SHACL_BASE_URI + "unnamed");
        assertThat(generator.generateRuleIRI("!!!", true)).isEqualTo(LOCAL_SHACL_BASE_URI + "unnamed");
    }

    @Test
    void defaultRuleIri() {
        assertThat(generator.generateDefaultRuleIRI()).isEqualTo(GLOBAL_SHACL_BASE_URI + "unknown-rule");
    }
}
