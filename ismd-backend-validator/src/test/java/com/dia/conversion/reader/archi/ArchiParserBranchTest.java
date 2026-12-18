package com.dia.conversion.reader.archi;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.HierarchyData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.PropertyData;
import com.dia.conversion.data.RelationshipData;
import com.dia.exception.FileParsingException;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.dia.constants.VocabularyConstants.ARCHI_NS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Edge cases of {@link ArchiParser} on small inline Archi documents: missing names, invalid identifiers,
 * publicity combinations, unresolved or template relationship ends, property-domain inference and property values.
 */
class ArchiParserBranchTest {

    private static final String ELI = "https://www.e-sbirka.cz/eli/cz/sb/2000/111/2024-01-01/dokument/norma/cast_1/par_1";

    // ---------- model name and metadata ----------

    @Test
    void blankModelName_isLeftNull() throws FileParsingException {
        OntologyData data = read(model("   ", "", "", ""));

        assertThat(data.getVocabularyMetadata().getName()).isNull();
        assertThat(data.getClasses()).isEmpty();
    }

    @Test
    void modelWithoutOwnProperties_ignoresElementPropertiesForDescription() throws FileParsingException {
        // The first <properties> in the document belongs to an element, not to the model.
        OntologyData data = read(model("Slovník", "",
                element("e1", "Pojem", prop("p-popis", "popis pojmu")), ""));

        assertThat(data.getVocabularyMetadata().getName()).isEqualTo("Slovník");
        assertThat(data.getVocabularyMetadata().getDescription()).isNull();
        assertThat(data.getClasses()).singleElement()
                .satisfies(c -> assertThat(c.getDescription()).isEqualTo("popis pojmu"));
    }

    // ---------- classes and properties ----------

    @Test
    void elementWithoutName_isNotAClass() throws FileParsingException {
        OntologyData data = read(model("S", "",
                "<element identifier=\"e1\" xsi:type=\"BusinessObject\"/>" + element("e2", "Pojem"), ""));

        assertThat(data.getClasses()).extracting(ClassData::getName).containsExactly("Pojem");
    }

    @Test
    void identifiers_blankAndInvalidAreIgnored_validIsKept() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("c1", "Prázdný", prop("p-id", "   "))
                        + element("c2", "Neplatný", prop("p-id", "not an iri"))
                        + element("c3", "Platný", prop("p-id", "https://slovník.gov.cz/test/pojem/platný"))
                        + element("v1", "Vlastnost prázdná", prop("p-typ", "typ vlastnosti"), prop("p-id", " "))
                        + element("v2", "Vlastnost neplatná", prop("p-typ", "typ vlastnosti"), prop("p-id", "a b c"))
                        + element("v3", "Vlastnost platná", prop("p-typ", "typ vlastnosti"),
                        prop("p-id", "https://slovník.gov.cz/test/pojem/vlastnost")),
                ""));

        Map<String, ClassData> classes = byName(data.getClasses(), ClassData::getName);
        assertThat(classes.get("Prázdný").getIdentifier()).isNull();
        assertThat(classes.get("Neplatný").getIdentifier()).isNull();
        assertThat(classes.get("Platný").getIdentifier()).isEqualTo("https://slovník.gov.cz/test/pojem/platný");

        Map<String, PropertyData> properties = byName(data.getProperties(), PropertyData::getName);
        assertThat(properties.get("Vlastnost prázdná").getIdentifier()).isNull();
        assertThat(properties.get("Vlastnost neplatná").getIdentifier()).isNull();
        assertThat(properties.get("Vlastnost platná").getIdentifier())
                .isEqualTo("https://slovník.gov.cz/test/pojem/vlastnost");
    }

    @Test
    void propertyType_isRecognisedCaseInsensitively_otherTypesAreClasses() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("a", "Přesně", prop("p-typ", "typ vlastnosti"))
                        + element("b", "Velkými", prop("p-typ", "Typ Vlastnosti"))
                        + element("c", "Objekt práva", prop("p-typ", "typ objektu"))
                        + element("d", "Bez typu", prop("p-typ", "   ")),
                ""));

        assertThat(data.getProperties()).extracting(PropertyData::getName)
                .containsExactlyInAnyOrder("Přesně", "Velkými");
        assertThat(data.getClasses()).extracting(ClassData::getName)
                .containsExactlyInAnyOrder("Objekt práva", "Bez typu");
    }

    @Test
    void publicity_valuesAreCleanedAndKept() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("c1", "Veřejný s ustanovením", prop("p-pub", "ano"), prop("p-prov", ELI))
                        + element("c2", "Neveřejný bez ustanovení", prop("p-pub", "ne"))
                        + element("c3", "Neplatné ELI", prop("p-pub", "ne"), prop("p-prov", "§ 5 zákona"))
                        + element("c4", "Jen ustanovení", prop("p-prov", ELI))
                        + element("v1", "Vlastnost neveřejná", prop("p-typ", "typ vlastnosti"),
                        prop("p-pub", "false"), prop("p-prov", ELI)),
                ""));

        Map<String, ClassData> classes = byName(data.getClasses(), ClassData::getName);
        assertThat(classes.get("Veřejný s ustanovením").getIsPublic()).isEqualTo("true");
        assertThat(classes.get("Veřejný s ustanovením").getPrivacyProvision()).isEqualTo(ELI);
        assertThat(classes.get("Neveřejný bez ustanovení").getIsPublic()).isEqualTo("false");
        assertThat(classes.get("Neveřejný bez ustanovení").getPrivacyProvision()).isNull();
        assertThat(classes.get("Neplatné ELI").getPrivacyProvision()).isEqualTo("§ 5 zákona");
        assertThat(classes.get("Jen ustanovení").getIsPublic()).isNull();
        assertThat(classes.get("Jen ustanovení").getPrivacyProvision()).isEqualTo(ELI);

        PropertyData property = data.getProperties().get(0);
        assertThat(property.getIsPublic()).isEqualTo("false");
        assertThat(property.getPrivacyProvision()).isEqualTo(ELI);
    }

    // ---------- property values ----------

    @Test
    void propertyValues_areUrlDecoded_undecodableKeptAsIs_missingValueIgnored() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("c1", "Kódovaný", prop("p-def", "slovn%C3%ADky"))
                        + element("c2", "Nedekódovatelný", prop("p-def", "100%zz"))
                        + element("c3", "Bez hodnoty",
                        "<property propertyDefinitionRef=\"p-def\"></property>"),
                ""));

        Map<String, ClassData> classes = byName(data.getClasses(), ClassData::getName);
        assertThat(classes.get("Kódovaný").getDefinition()).isEqualTo("slovníky");
        assertThat(classes.get("Nedekódovatelný").getDefinition()).isEqualTo("100%zz");
        assertThat(classes.get("Bez hodnoty").getDefinition()).isNull();
    }

    @Test
    void unknownPropertiesWithValues_areCollected_definitionsWithoutNameAreSkipped() throws FileParsingException {
        ArchiParser parser = new ArchiParser();
        parser.readArchiFromString(model("S", "",
                element("c1", "A", prop("p-x", "hodnota"), prop("p-noname", "x"))
                        + element("c2", "B", prop("p-x", ""))
                        + element("c3", "C", prop("p-def", "definice")),
                ""));

        assertThat(parser.getPropertyMapping()).doesNotContainKey("p-noname");
        assertThat(parser.getUnknownPropertyDefinitions()).containsEntry("p-x", "poznámka autora");
        // only the non-empty value of the unknown property counts
        assertThat(parser.getUnknownPropertyValues()).containsOnlyKeys("poznámka autora");
        assertThat(parser.getUnknownPropertyValues().get("poznámka autora")).hasSize(1);
    }

    // ---------- property domains ----------

    @Test
    void composition_setsDomainOnlyForResolvedPropertyTargets() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("c", "Řidič")
                        + element("c2", "Vozidlo")
                        + element("p1", "Jméno", prop("p-typ", "typ vlastnosti"))
                        + element("p2", "Bez domény", prop("p-typ", "typ vlastnosti")),
                relationship("r1", "Composition", "c", "p1", "")
                        + relationship("r2", "Composition", "c", "c2", "")          // target is not a property
                        + relationship("r3", "Composition", "missing", "p2", ""))); // unknown source

        Map<String, PropertyData> properties = byName(data.getProperties(), PropertyData::getName);
        assertThat(properties.get("Jméno").getDomain()).isEqualTo("Řidič");
        assertThat(properties.get("Bez domény").getDomain()).isNull();
    }

    @Test
    void subProperty_inheritsDomainOfSuperProperty_onlyWhenItHasNone() throws FileParsingException {
        String typVlastnosti = prop("p-typ", "typ vlastnosti");
        OntologyData data = read(model("S", "",
                element("c", "Osoba")
                        + element("c2", "Firma")
                        + "<element identifier=\"anon\" xsi:type=\"BusinessObject\"/>"
                        + element("super", "Jméno", typVlastnosti)
                        + element("sub", "Křestní jméno", typVlastnosti)
                        + element("own", "Obchodní jméno", typVlastnosti)
                        + element("superNone", "Kód", typVlastnosti)
                        + element("subNone", "Kód podrobný", typVlastnosti)
                        + element("superBlank", "Údaj", typVlastnosti)
                        + element("subBlank", "Údaj podrobný", typVlastnosti),
                relationship("d1", "Composition", "c", "super", "")
                        + relationship("d2", "Composition", "c2", "own", "")
                        + relationship("d3", "Composition", "anon", "superBlank", "")  // domain "" (unnamed class)
                        + relationship("d4", "Composition", "anon", "subBlank", "")
                        + relationship("h1", "Specialization", "sub", "super", "")
                        + relationship("h2", "Specialization", "own", "super", "")
                        + relationship("h3", "Specialization", "subNone", "superNone", "")
                        + relationship("h4", "Specialization", "subBlank", "superBlank", "")
                        + relationship("h5", "Specialization", "c2", "c", "")          // class hierarchy
                        + relationship("h6", "Specialization", "sub", "c", "")));      // property → class

        Map<String, PropertyData> properties = byName(data.getProperties(), PropertyData::getName);
        assertThat(properties.get("Křestní jméno").getDomain()).isEqualTo("Osoba");
        assertThat(properties.get("Obchodní jméno").getDomain()).isEqualTo("Firma");
        assertThat(properties.get("Kód podrobný").getDomain()).isNull();
        assertThat(properties.get("Údaj podrobný").getDomain()).isEmpty();
        assertThat(data.getHierarchies()).extracting(HierarchyData::getSubClass)
                .containsExactlyInAnyOrder("Křestní jméno", "Obchodní jméno", "Kód podrobný", "Údaj podrobný",
                        "Firma", "Křestní jméno");
    }

    // ---------- relationships ----------

    @Test
    void associations_withoutNameOrUnresolvedEnd_areSkipped() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("a", "Řidič") + element("b", "Vozidlo"),
                relationship("r1", "Association", "a", "b", "<name xml:lang=\"cs\">řídí</name>")
                        + relationship("r2", "Association", "a", "b", "")
                        + relationship("r3", "Association", "a", "b", "<name/>")
                        + relationship("r4", "Association", "a", "missing", "<name>vlastní</name>")
                        + relationship("r5", "Association", "missing", "b", "<name>patří</name>")
                        + relationship("r6", "Aggregation", "a", "b", "<name>jiný typ</name>")));

        assertThat(data.getRelationships()).singleElement().satisfies(r -> {
            assertThat(r.getName()).isEqualTo("řídí");
            assertThat(r.getDomain()).isEqualTo("Řidič");
            assertThat(r.getRange()).isEqualTo("Vozidlo");
            assertThat(r.getRelationshipType()).isEqualTo("Association");
        });
    }

    @Test
    void association_withValidIdentifier_keepsIt() throws FileParsingException {
        String iri = "https://slovník.gov.cz/test/pojem/řídí";
        OntologyData data = read(model("S", "",
                element("a", "Řidič") + element("b", "Vozidlo"),
                relationship("r1", "Association", "a", "b",
                        "<name>řídí</name><properties>" + prop("p-id", iri)
                                + prop("p-pub", "ano") + "</properties>")));

        RelationshipData relationship = data.getRelationships().get(0);
        assertThat(relationship.getIdentifier()).isEqualTo(iri);
        assertThat(relationship.getIsPublic()).isEqualTo("true");
    }

    @Test
    void association_withBlankInvalidOrMissingIdentifier_keepsArchiId() throws FileParsingException {
        // A blank or invalid identifier property is ignored, so the relationship keeps its Archi id.
        OntologyData data = read(model("S", "",
                element("a", "Řidič") + element("b", "Vozidlo"),
                relationship("r1", "Association", "a", "b",
                        "<name>prázdný</name><properties>" + prop("p-id", "  ") + "</properties>")
                        + relationship("r2", "Association", "a", "b",
                        "<name>neplatný</name><properties>" + prop("p-id", "not an iri") + "</properties>")
                        + relationship("r3", "Association", "a", "b", "<name>bez identifikátoru</name>")));

        assertThat(data.getRelationships())
                .extracting(RelationshipData::getName, RelationshipData::getIdentifier)
                .containsExactlyInAnyOrder(
                        tuple("prázdný", "r1"),
                        tuple("neplatný", "r2"),
                        tuple("bez identifikátoru", "r3"));
        assertThat(data.getRelationships()).allSatisfy(r -> {
            assertThat(r.getDomain()).isEqualTo("Řidič");
            assertThat(r.getRange()).isEqualTo("Vozidlo");
        });
    }

    // ---------- hierarchies ----------

    @Test
    void specializations_withTemplateUnnamedOrUnresolvedEnds_areSkipped() throws FileParsingException {
        OntologyData data = read(model("S", "",
                element("s", "Subjekt") + element("o", "Objekt") + element("v", "Vlastnost")
                        + element("a", "Řidič") + element("b", "Osoba")
                        + "<element identifier=\"n\" xsi:type=\"BusinessObject\"/>",
                relationship("h1", "Specialization", "a", "b",
                        "<name>je</name><properties>" + prop("p-popis", "popis") + prop("p-def", "def")
                                + "</properties>")
                        + relationship("h2", "Specialization", "s", "b", "")
                        + relationship("h3", "Specialization", "a", "o", "")
                        + relationship("h4", "Specialization", "v", "b", "")
                        + relationship("h5", "Specialization", "a", "s", "")
                        + relationship("h6", "Specialization", "o", "b", "")
                        + relationship("h7", "Specialization", "a", "v", "")
                        + relationship("h8", "Specialization", "a", "missing", "")
                        + relationship("h9", "Specialization", "missing", "b", "")
                        + relationship("h10", "Specialization", "n", "b", "")));

        assertThat(data.getHierarchies()).singleElement().satisfies(h -> {
            assertThat(h.getSubClass()).isEqualTo("Řidič");
            assertThat(h.getSuperClass()).isEqualTo("Osoba");
            assertThat(h.getRelationshipId()).isEqualTo("h1");
            assertThat(h.getDescription()).isEqualTo("popis");
            assertThat(h.getDefinition()).isEqualTo("def");
        });
    }

    // ---------- multilingual names ----------

    @Test
    void getNameNodes_collectsOnlyNonCzechLanguageNames() throws Exception {
        Element element = parseElement("<element xmlns=\"" + ARCHI_NS + "\">"
                + "<name xml:lang=\"cs\">Řidič</name>"
                + "<name>Bez jazyka</name>"
                + "<name xml:lang=\"en\">Driver</name>"
                + "<name xml:lang=\"de\">Fahrer</name>"
                + "</element>");
        Map<String, String> result = new HashMap<>();

        ArchiParser.getNameNodes(element, result, LoggerFactory.getLogger(ArchiParserBranchTest.class));

        assertThat(result).containsOnly(Map.entry("lang=en", "Driver"), Map.entry("lang=de", "Fahrer"));
    }

    // ---------- errors ----------

    @Test
    void doctypeIsRefused() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE model [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<model xmlns=\"" + ARCHI_NS + "\"><name>&x;</name></model>";

        assertThatThrownBy(() -> read(xxe)).isInstanceOf(FileParsingException.class);
    }

    // ---------- helpers ----------

    private static OntologyData read(String xml) throws FileParsingException {
        return new ArchiParser().readArchiFromString(xml);
    }

    private static <T> Map<String, T> byName(java.util.List<T> items, Function<T, String> name) {
        return items.stream().collect(Collectors.toMap(name, Function.identity()));
    }

    /**
     * A model with fixed property definitions: p-typ (typ), p-popis, p-id (identifikátor), p-def (definice),
     * p-pub (je pojem veřejný?), p-prov (ustanovení), p-x (unknown) and p-noname (no name).
     */
    private static String model(String name, String modelProperties, String elements, String relationships) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<model xmlns=\"" + ARCHI_NS + "\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " identifier=\"m\">"
                + "<name xml:lang=\"cs\">" + name + "</name>"
                + modelProperties
                + "<elements>" + elements + "</elements>"
                + "<relationships>" + relationships + "</relationships>"
                + "<propertyDefinitions>"
                + propertyDefinition("p-typ", "typ")
                + propertyDefinition("p-popis", "popis")
                + propertyDefinition("p-id", "identifikátor")
                + propertyDefinition("p-def", "definice")
                + propertyDefinition("p-pub", "je pojem veřejný?")
                + propertyDefinition("p-prov", "ustanovení dokládající neveřejnost")
                + propertyDefinition("p-x", "poznámka autora")
                + "<propertyDefinition identifier=\"p-noname\" type=\"string\"/>"
                + "</propertyDefinitions>"
                + "</model>";
    }

    private static String propertyDefinition(String id, String name) {
        return "<propertyDefinition identifier=\"" + id + "\" type=\"string\"><name>" + name + "</name>"
                + "</propertyDefinition>";
    }

    private static String element(String id, String name, String... properties) {
        StringBuilder sb = new StringBuilder("<element identifier=\"" + id + "\" xsi:type=\"BusinessObject\">"
                + "<name xml:lang=\"cs\">" + name + "</name>");
        if (properties.length > 0) {
            sb.append("<properties>").append(String.join("", properties)).append("</properties>");
        }
        return sb.append("</element>").toString();
    }

    private static String prop(String ref, String value) {
        return "<property propertyDefinitionRef=\"" + ref + "\"><value xml:lang=\"cs\">" + value + "</value></property>";
    }

    private static String relationship(String id, String type, String source, String target, String content) {
        return "<relationship identifier=\"" + id + "\" source=\"" + source + "\" target=\"" + target
                + "\" xsi:type=\"" + type + "\">" + content + "</relationship>";
    }

    private static Element parseElement(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return doc.getDocumentElement();
    }
}
