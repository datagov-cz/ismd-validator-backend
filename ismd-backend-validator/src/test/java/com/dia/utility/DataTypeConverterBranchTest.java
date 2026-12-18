package com.dia.utility;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Branch-focused tests for {@link DataTypeConverter} using a real Jena model,
 * complementing the mock-based {@link DataTypeConverterUnitTest}.
 */
class DataTypeConverterBranchTest {

    private static final String XSD = "http://www.w3.org/2001/XMLSchema#";

    private Model model;

    @BeforeEach
    void setUp() {
        model = ModelFactory.createDefaultModel();
    }

    private Literal literal(String value, String propertyName) {
        return DataTypeConverter.createTypedLiteral(value, model, null, propertyName);
    }

    @ParameterizedTest
    @CsvSource({
            "true,boolean",
            "Ano,boolean",
            "no,boolean",
            "https://slovník.gov.cz/pojem/osoba,anyURI",
            "2024-01-15T10:30:00+02:00,dateTimeStamp",
            "2024-01-15T10:30:00Z,dateTimeStamp",
            "2024-01-15,date",
            "15.01.2024,date",
            "5.1.2024,date",
            "10:30:15,time",
            "10:30,time",
            "2024-01-15T10:30:00,dateTime",
            "15.01.2024 10:30:00,dateTime",
            "-42,integer",
            "3.14,double",
            "-0.5,double",
            "plain text,string"
    })
    void detectsDatatypeFromValue(String value, String xsdLocalName) {
        Literal result = literal(value, "nějakáVlastnost");

        assertThat(result.getDatatypeURI()).isEqualTo(XSD + xsdLocalName);
        assertThat(result.getLexicalForm()).isNotBlank();
    }

    @Test
    void booleanLiteralValueFollowsCzechAndEnglishSynonyms() {
        assertThat(literal("ANO", "x").getBoolean()).isTrue();
        assertThat(literal("yes", "x").getBoolean()).isTrue();
        assertThat(literal("TRUE", "x").getBoolean()).isTrue();
        assertThat(literal("ne", "x").getBoolean()).isFalse();
        assertThat(literal("false", "x").getBoolean()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"alternativní-název", "Alternative-Name", "alternativníNázev", "nějakýAlternativní-název"})
    void alternativeNamePropertiesBecomeCzechLangStrings(String propertyName) {
        Literal result = literal("Občan", propertyName);

        assertThat(result.getLanguage()).isEqualTo("cs");
        assertThat(result.getDatatypeURI()).isEqualTo(RDF.langString.getURI());
        assertThat(result.getLexicalForm()).isEqualTo("Občan");
    }

    @Test
    void namePropertyWithoutAlternativeIsPlainString() {
        assertThat(literal("Občan", "název").getDatatypeURI()).isEqualTo(XSD + "string");
    }

    @ParameterizedTest
    @CsvSource({
            "en,alternativní-název",
            "cs,popis",
            "de,"
    })
    void explicitLanguageAlwaysWins(String lang, String propertyName) {
        Literal result = DataTypeConverter.createTypedLiteral("123", model, lang, propertyName);

        assertThat(result.getLanguage()).isEqualTo(lang);
        assertThat(result.getLexicalForm()).isEqualTo("123");
    }

    @Test
    void emptyLanguageIsIgnoredAndDetectionApplies() {
        Literal result = DataTypeConverter.createTypedLiteral("123", model, "", "x");

        assertThat(result.getLanguage()).isEmpty();
        assertThat(result.getDatatypeURI()).isEqualTo(XSD + "integer");
    }

    @ParameterizedTest
    @ValueSource(strings = {"datumAČasVzniku", "okamžikVzniku", "timestamp", "popis", "isActive"})
    void undetectableValueStaysStringWhateverThePropertyName(String propertyName) {
        Literal result = literal("2024-01-15 10:30", propertyName);

        assertThat(result.getDatatypeURI()).isEqualTo(XSD + "string");
        assertThat(result.getLexicalForm()).isEqualTo("2024-01-15 10:30");
    }

    @Test
    void freeTextOnPopisIsNotTurnedIntoBoolean() {
        Literal result = literal("Osoba, která řídí vozidlo", "popis");

        assertThat(result.getDatatypeURI()).isEqualTo(XSD + "string");
        assertThat(result.getLexicalForm()).isEqualTo("Osoba, která řídí vozidlo");
    }

    @Test
    void addTypedPropertyStoresTypedLiteral() {
        Resource subject = model.createResource("https://example.org/s");
        Property property = model.createProperty("https://example.org/počet");

        DataTypeConverter.addTypedProperty(subject, property, "17", null, model);

        RDFNode object = subject.getProperty(property).getObject();
        assertThat(object.asLiteral().getInt()).isEqualTo(17);
        assertThat(object.asLiteral().getDatatypeURI()).isEqualTo(XSD + "integer");
    }

    @Test
    void integerBeyondIntRangeStaysInteger() {
        Resource subject = model.createResource("https://example.org/s");
        Property property = model.createProperty("https://example.org/hodnota");

        DataTypeConverter.addTypedProperty(subject, property, "99999999999", null, model);

        Literal stored = subject.getProperty(property).getLiteral();
        assertThat(stored.getLexicalForm()).isEqualTo("99999999999");
        assertThat(stored.getDatatypeURI()).isEqualTo(XSD + "integer");
        assertThat(stored.getLong()).isEqualTo(99_999_999_999L);
    }

    @Test
    void addTypedPropertyWithEmptyLanguageAppliesDetection() {
        Resource subject = model.createResource("https://example.org/s");
        Property property = model.createProperty("https://example.org/hodnota");

        DataTypeConverter.addTypedProperty(subject, property, "99999999999", "", model);

        Literal stored = subject.getProperty(property).getLiteral();
        assertThat(stored.getLanguage()).isEmpty();
        assertThat(stored.getDatatypeURI()).isEqualTo(XSD + "integer");
    }

    @ParameterizedTest
    @ValueSource(strings = {"itemCount", "phoneNumber", "integerValue", "quantity"})
    void countLikePropertyWithNonNumericValueIsStoredAsPlainString(String localName) {
        Resource subject = model.createResource("https://example.org/s");
        Property property = model.createProperty("https://example.org/" + localName);

        DataTypeConverter.addTypedProperty(subject, property, "mnoho", null, model);

        Literal stored = subject.getProperty(property).getLiteral();
        assertThat(stored.getLexicalForm()).isEqualTo("mnoho");
        assertThat(stored.getDatatypeURI()).isEqualTo(XSD + "string");
    }

    @Test
    void addTypedPropertyFallsBackToLanguageLiteralWhenCreationFails() {
        Model failingModel = mock(Model.class);
        Resource subject = mock(Resource.class);
        Property property = mock(Property.class);
        when(property.getLocalName()).thenReturn("popis");
        when(failingModel.createLiteral(anyString(), anyString())).thenThrow(new IllegalStateException("boom"));

        DataTypeConverter.addTypedProperty(subject, property, "Text", "cs", failingModel);

        verify(subject).addProperty(property, "Text", "cs");
    }

    @Test
    void addTypedPropertyWithLanguageAddsLanguageLiteral() {
        Resource subject = model.createResource("https://example.org/s");
        Property property = model.createProperty("https://example.org/název");

        DataTypeConverter.addTypedProperty(subject, property, "Osoba", "cs", model);

        Literal stored = subject.getProperty(property).getLiteral();
        assertThat(stored.getLanguage()).isEqualTo("cs");
        assertThat(stored.getLexicalForm()).isEqualTo("Osoba");
    }

    @Test
    void isDateTimeStampBranches() {
        assertThat(DataTypeConverter.isDateTimeStamp(null)).isFalse();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15T10:30:00-05:00")).isTrue();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15T10:30:00Z")).isTrue();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15 10:30+02:00")).isTrue();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15 10:30+01:00")).isTrue();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15 10:30-00:00")).isTrue();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15 10:30+03:00")).isFalse();
        assertThat(DataTypeConverter.isDateTimeStamp("2024-01-15")).isFalse();
    }

    @Test
    void isUriRejectsNullRelativeAndSchemeOnly() {
        assertThat(DataTypeConverter.isUri(null)).isFalse();
        assertThat(DataTypeConverter.isUri("relative/path")).isFalse();
        assertThat(DataTypeConverter.isUri("https://")).isFalse();
        assertThat(DataTypeConverter.isUri("urn:isbn:123")).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "xsd:notAType", "foo"})
    void getXsdTypeUriReturnsNullForMissingOrUnknown(String type) {
        assertThat(DataTypeConverter.getXSDTypeURI(type)).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "xsd:string," + XSD + "string",
            "' dateTimeStamp '," + XSD + "dateTimeStamp",
            "http://www.w3.org/2001/XMLSchema#integer,http://www.w3.org/2001/XMLSchema#integer",
            "http://example.org/custom,http://example.org/custom"
    })
    void getXsdTypeUriResolvesKnownTypes(String type, String expected) {
        assertThat(DataTypeConverter.getXSDTypeURI(type)).isEqualTo(expected);
    }

    @Test
    void isValidXsdType() {
        assertThat(DataTypeConverter.isValidXSDType("gYearMonth")).isTrue();
        assertThat(DataTypeConverter.isValidXSDType("xsd:string")).isFalse();
    }

    @Test
    void literalForXsdTypesUsesJenaDatatypes() {
        assertThat(literal("2024-01-15", "x").getDatatype()).isEqualTo(XSDDatatype.XSDdate);
        assertThat(literal("2024-01-15T10:30:00Z", "x").getDatatype()).isEqualTo(XSDDatatype.XSDdateTimeStamp);
    }
}
