package com.dia.conversion.reader.ea;

import com.dia.conversion.data.ClassData;
import com.dia.conversion.data.HierarchyData;
import com.dia.conversion.data.OntologyData;
import com.dia.conversion.data.PropertyData;
import com.dia.conversion.data.RelationshipData;
import com.dia.exception.FileContentException;
import com.dia.utility.TemporalValues;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Branch-level tests for {@link EnterpriseArchitectReader} driven by small, hand-written XMI exports.
 */
class EnterpriseArchitectReaderBranchTest {

    private static final String PKG = "EAPK_VOC";

    private final EnterpriseArchitectReader reader = new EnterpriseArchitectReader();

    // ===================================================================== XMI builders

    private static String xmi(String model, String elements, String connectors, String stereotypes) {
        return """
                <?xml version='1.0' encoding='UTF-8'?>
                <xmi:XMI xmlns:xmi="http://schema.omg.org/spec/XMI/2.1" xmlns:uml="http://schema.omg.org/spec/UML/2.1"
                         xmlns:Slovniky="http://www.sparxsystems.com/profiles/Slovniky/1.1.0" xmi:version="2.1">
                  <uml:Model xmi:type="uml:Model" name="EA_Model">
                %s
                  </uml:Model>
                  <xmi:Extension extender="Enterprise Architect">
                    <elements>
                %s
                    </elements>
                    <connectors>
                %s
                    </connectors>
                  </xmi:Extension>
                %s
                </xmi:XMI>
                """.formatted(model, elements, connectors, stereotypes);
    }

    /** A standard vocabulary: package {@value #PKG} marked by an EA extension with the slovnikyPackage stereotype. */
    private static String vocabulary(String classes, String elements, String connectors) {
        return xmi(pkg(PKG, "Slovník", classes),
                ext(PKG, "uml:Package", "slovnikyPackage", "") + elements,
                connectors, "");
    }

    private static String pkg(String id, String name, String inner) {
        return "<packagedElement xmi:type=\"uml:Package\" xmi:id=\"" + id + "\" name=\"" + name + "\">"
                + inner + "</packagedElement>";
    }

    private static String cls(String id, String name) {
        return "<packagedElement xmi:type=\"uml:Class\" xmi:id=\"" + id + "\" name=\"" + name + "\"/>";
    }

    private static String ext(String id, String stereotype, String tags) {
        return ext(id, "uml:Class", stereotype, tags);
    }

    private static String ext(String id, String type, String stereotype, String tags) {
        return "<element xmi:idref=\"" + id + "\" xmi:type=\"" + type + "\">"
                + "<properties stereotype=\"" + stereotype + "\"/>"
                + "<tags>" + tags + "</tags></element>";
    }

    private static String tag(String name, String value) {
        return "<tag name=\"" + name + "\" value=\"" + value + "\"/>";
    }

    private static String conn(String id, String name, String source, String target,
                               String eaType, String stereotype, String tags) {
        StringBuilder sb = new StringBuilder("<connector");
        if (id != null) {
            sb.append(" xmi:id=\"").append(id).append('"');
        }
        sb.append(" name=\"").append(name).append("\">");
        if (source != null) {
            sb.append("<source xmi:idref=\"").append(source).append("\"/>");
        }
        if (target != null) {
            sb.append("<target xmi:idref=\"").append(target).append("\"/>");
        }
        if (eaType != null || stereotype != null) {
            sb.append("<properties");
            if (eaType != null) {
                sb.append(" ea_type=\"").append(eaType).append('"');
            }
            if (stereotype != null) {
                sb.append(" stereotype=\"").append(stereotype).append('"');
            }
            sb.append("/>");
        }
        sb.append("<tags>").append(tags).append("</tags></connector>");
        return sb.toString();
    }

    private OntologyData read(String xml) throws Exception {
        return reader.readXmiFromBytes(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static ClassData classNamed(OntologyData data, String name) {
        return data.getClasses().stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }

    private static PropertyData propertyNamed(OntologyData data, String name) {
        return data.getProperties().stream().filter(p -> name.equals(p.getName())).findFirst().orElseThrow();
    }

    private static List<String> classNames(OntologyData data) {
        return data.getClasses().stream().map(ClassData::getName).collect(Collectors.toList());
    }

    // ===================================================================== vocabulary package

    @Nested
    class VocabularyPackage {

        @Test
        void packageIsFoundByNamespacePrefixedStereotypeAfterSkippingOtherPackages() throws Exception {
            String model = cls("EAID_LOOSE_FIRST", "Not a package")
                    + pkg("EAPK_OTHER", "Other stereotype", "")
                    + pkg("EAPK_NOEXT", "No extension", "")
                    + pkg("EAPK_NS", "Namespaced vocabulary", cls("EAID_C", "Věc"));
            // the loose class sits inside a package that is not a vocabulary, so it is never read
            model = pkg("EAPK_WRAP", "Wrapper", model);
            String elements = ext("EAPK_OTHER", "uml:Package", "regularPackage", "")
                    + ext("EAID_C", "typObjektu", "");
            String stereotypes = "<Slovniky:slovnikyPackage base_Package=\"EAPK_NS\"/>";

            OntologyData data = read(xmi(model, elements, "", stereotypes));

            assertThat(data.getVocabularyMetadata().getName()).isEqualTo("Namespaced vocabulary");
            // no EA extension for the package: no description and no creation date
            assertThat(data.getVocabularyMetadata().getDescription()).isNull();
            assertThat(data.getVocabularyMetadata().getDateOfCreation()).isNull();
            assertThat(classNames(data)).containsExactly("Věc");
        }

        @Test
        void packageWithOnlyNonVocabularyStereotypesIsRejected() {
            String xml = xmi(pkg("EAPK_A", "A", ""), ext("EAPK_A", "uml:Package", "other", ""), "", "");

            assertThatThrownBy(() -> read(xml)).isInstanceOf(FileContentException.class)
                    .hasMessageContaining("slovnikyPackage");
        }

        @Test
        void plainSubPackagesBelongToTheVocabularyButNestedVocabulariesDoNot() throws Exception {
            String classes = cls("EAID_TOP", "Top")
                    + pkg("EAPK_SUB", "Sub", cls("EAID_SUB", "InSub")
                    + pkg("EAPK_SUBSUB", "SubSub", cls("EAID_DEEP", "Deep")))
                    + pkg("EAPK_NESTED_VOC", "Nested vocabulary", cls("EAID_NESTED", "Nested"));
            String elements = ext("EAPK_NESTED_VOC", "uml:Package", "slovnikyPackage", "")
                    + ext("EAID_TOP", "typObjektu", "")
                    + ext("EAID_SUB", "typObjektu", "")
                    + ext("EAID_DEEP", "typObjektu", "")
                    + ext("EAID_NESTED", "typObjektu", "");

            OntologyData data = read(vocabulary(classes, elements, ""));

            assertThat(classNames(data)).containsExactlyInAnyOrder("Top", "InSub", "Deep");
        }

        @Test
        void blankCreatedIsIgnoredAndModificationIsTheLatestOfAllElements() throws Exception {
            String model = pkg(PKG, "Slovník", cls("EAID_A", "A") + cls("EAID_B", "B"));
            String elements = "<element xmi:idref=\"" + PKG + "\" xmi:type=\"uml:Package\">"
                    + "<properties stereotype=\"slovnikyPackage\"/>"
                    + "<project created=\"\" modified=\"2025-01-01 10:00:00\"/>"
                    + "<tags>" + tag("popis slovníku", "Popis slovníku") + "</tags></element>"
                    + "<element xmi:idref=\"EAID_A\" xmi:type=\"uml:Class\"><properties stereotype=\"typObjektu\"/>"
                    + "<project created=\"2024-01-01 00:00:00\" modified=\"2025-06-30 12:30:00\"/></element>"
                    + "<element xmi:idref=\"EAID_B\" xmi:type=\"uml:Class\"><properties stereotype=\"typObjektu\"/>"
                    + "<project modified=\"not a timestamp\"/></element>";

            OntologyData data = read(xmi(model, elements, "", ""));

            assertThat(data.getVocabularyMetadata().getDescription()).isEqualTo("Popis slovníku");
            assertThat(data.getVocabularyMetadata().getDateOfCreation()).isNull();
            String expected = TemporalValues.toDateTimeStamp(
                    TemporalValues.parseEaTimestamp("2025-06-30 12:30:00").orElseThrow());
            assertThat(data.getVocabularyMetadata().getDateOfModification()).isEqualTo(expected);
        }
    }

    // ===================================================================== elements

    @Nested
    class Elements {

        @Test
        void namespacePrefixedStereotypesDefineClassesAndProperties() throws Exception {
            String classes = cls("EAID_C", "Osoba") + cls("EAID_S", "Úřad") + cls("EAID_P", "jméno");
            String stereotypes = "<Slovniky:typObjektu base_Class=\"EAID_C\"/>"
                    + "<Slovniky:typSubjektu base_Class=\"EAID_S\"/>"
                    + "<Slovniky:typVlastnosti base_Class=\"EAID_P\"/>";
            String xml = xmi(pkg(PKG, "Slovník", classes),
                    ext(PKG, "uml:Package", "slovnikyPackage", ""), "", stereotypes);

            OntologyData data = read(xml);

            assertThat(classNamed(data, "Osoba").getType()).isEqualTo("Objekt práva");
            assertThat(classNamed(data, "Úřad").getType()).isEqualTo("Subjekt práva");
            assertThat(data.getProperties()).extracting(PropertyData::getName).containsExactly("jméno");
        }

        @Test
        void elementsWithoutUsableStereotypeOrNameAreSkipped() throws Exception {
            String classes = cls("EAID_NOEXT", "Bez rozšíření")
                    + cls("EAID_REL", "Vztah jako třída")
                    + cls("EAID_EMPTY", "Prázdný stereotyp")
                    + cls("EAID_BLANK", "   ")
                    + "<packagedElement xmi:type=\"uml:Enumeration\" xmi:id=\"EAID_ENUM\" name=\"Výčet\"/>";
            String elements = ext("EAID_REL", "typVztahu", "")
                    + ext("EAID_EMPTY", "", "")
                    + ext("EAID_BLANK", "typObjektu", "")
                    + ext("EAID_ENUM", "typObjektu", "");

            OntologyData data = read(vocabulary(classes, elements, ""));

            assertThat(data.getClasses()).isEmpty();
            assertThat(data.getProperties()).isEmpty();
        }

        @Test
        void objectTypesTaggedAsPropertyTypesAreNotClasses() throws Exception {
            String classes = cls("EAID_EXACT", "Exact") + cls("EAID_CONTAINS", "Contains")
                    + cls("EAID_OBJ", "Object") + cls("EAID_BLANKTYP", "BlankTyp");
            String elements = ext("EAID_EXACT", "typObjektu", tag("typ", "typ vlastnosti"))
                    + ext("EAID_CONTAINS", "typSubjektu", tag("typ", "Vlastnost subjektu"))
                    + ext("EAID_OBJ", "typObjektu", tag("typ", "typ objektu"))
                    + ext("EAID_BLANKTYP", "typObjektu", tag("typ", "   "));

            OntologyData data = read(vocabulary(classes, elements, ""));

            assertThat(classNames(data)).containsExactlyInAnyOrder("Object", "BlankTyp");
        }

        @Test
        void typeFallsBackToTheTypAttributeOfANamespacedStereotype() throws Exception {
            String classes = cls("EAID_C", "Kept") + cls("EAID_P", "Skipped");
            String stereotypes = "<Slovniky:typObjektu base_Class=\"EAID_C\"/>"
                    + "<Slovniky:typObjektu base_Class=\"EAID_P\" typ=\"typ vlastnosti\"/>";
            String xml = xmi(pkg(PKG, "Slovník", classes),
                    ext(PKG, "uml:Package", "slovnikyPackage", ""), "", stereotypes);

            OntologyData data = read(xml);

            assertThat(classNames(data)).containsExactly("Kept");
        }
    }

    // ===================================================================== tagged values

    @Nested
    class TaggedValues {

        @Test
        void directAttributesAreUsedWhenNoTagMatches() throws Exception {
            String elements = "<element xmi:idref=\"EAID_C\" xmi:type=\"uml:Class\""
                    + " popis=\"Popis z atributu\" definice=\"   \" zdroj=\"#NOTES# jen poznámka\">"
                    + "<properties stereotype=\"typObjektu\"/></element>";

            OntologyData data = read(vocabulary(cls("EAID_C", "C"), elements, ""));

            ClassData c = classNamed(data, "C");
            assertThat(c.getDescription()).isEqualTo("Popis z atributu");
            assertThat(c.getDefinition()).isNull();
            assertThat(c.getSource()).isNull();
        }

        @Test
        void emptyTagsAndUnnamedTagsAreSkippedInFavourOfLaterMatches() throws Exception {
            String tags = "<tag name=\"   \" value=\"ignored\"/>"
                    + tag("1. základ - popis", "")
                    + tag("popis", "Skutečný popis")
                    + tag("Neznámý tag", "hodnota")
                    + tag("Jiný neznámý", "");

            OntologyData data = read(vocabulary(cls("EAID_C", "C"), ext("EAID_C", "typObjektu", tags), ""));

            assertThat(classNamed(data, "C").getDescription()).isEqualTo("Skutečný popis");
        }

        @Test
        void booleanTagsKeepTheirRawValue() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B") + cls("EAID_C", "C");
            String elements = ext("EAID_A", "typObjektu",
                    tag("je pojem sdílen v PPDF?", "Ne") + tag("je pojem veřejný?", "No"))
                    + ext("EAID_B", "typObjektu",
                    tag("je pojem sdílen v PPDF?", "Yes") + tag("je pojem veřejný?", "Ano"))
                    + ext("EAID_C", "typObjektu",
                    tag("je pojem sdílen v PPDF?", "možná"));

            OntologyData data = read(vocabulary(classes, elements, ""));

            assertThat(classNamed(data, "A").getSharedInPPDF()).isEqualTo("Ne");
            assertThat(classNamed(data, "A").getIsPublic()).isEqualTo("No");
            assertThat(classNamed(data, "B").getSharedInPPDF()).isEqualTo("Yes");
            assertThat(classNamed(data, "B").getIsPublic()).isEqualTo("Ano");
            assertThat(classNamed(data, "C").getSharedInPPDF()).isEqualTo("možná");
            assertThat(classNamed(data, "C").getIsPublic()).isNull();
        }

        @Test
        void invalidIdentifiersAreDroppedForClassesPropertiesAndRelationships() throws Exception {
            String bad = tag("identifikátor", "not an iri");
            String classes = cls("EAID_C", "C") + cls("EAID_P", "p") + cls("EAID_D", "D");
            String elements = ext("EAID_C", "typObjektu", bad)
                    + ext("EAID_P", "typVlastnosti", bad)
                    + ext("EAID_D", "typObjektu", tag("identifikátor", "https://example.org/d"));
            String connectors = conn(null, "vztah", "EAID_C", "EAID_D", "Association", "typVztahu", bad);

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(classNamed(data, "C").getIdentifier()).isNull();
            assertThat(classNamed(data, "D").getIdentifier()).isEqualTo("https://example.org/d");
            assertThat(propertyNamed(data, "p").getIdentifier()).isNull();
            assertThat(data.getRelationships()).singleElement()
                    .satisfies(r -> assertThat(r.getIdentifier()).isNull());
        }

        @Test
        void sourcesAreFilteredPartByPart() throws Exception {
            String classes = cls("EAID_SHORT", "Short") + cls("EAID_ALLBAD", "AllBad")
                    + cls("EAID_MIXED", "Mixed") + cls("EAID_P", "p");
            String elements = ext("EAID_SHORT", "typObjektu", tag("zdroj", "ab"))
                    + ext("EAID_ALLBAD", "typObjektu", tag("zdroj", "a;b;c"))
                    + ext("EAID_MIXED", "typObjektu",
                    tag("zdroj", "https://x.cz/a; -- ;https://y.cz/b")
                            + tag("související zdroj", "https://z.cz/c"))
                    + ext("EAID_P", "typVlastnosti",
                    tag("zdroj", "!!") + tag("související zdroj", "https://z.cz/p; ?"));

            OntologyData data = read(vocabulary(classes, elements, ""));

            assertThat(classNamed(data, "Short").getSource()).isNull();
            assertThat(classNamed(data, "AllBad").getSource()).isNull();
            assertThat(classNamed(data, "Mixed").getSource()).isEqualTo("https://x.cz/a;https://y.cz/b");
            assertThat(classNamed(data, "Mixed").getRelatedSource()).isEqualTo("https://z.cz/c");
            assertThat(propertyNamed(data, "p").getSource()).isNull();
            assertThat(propertyNamed(data, "p").getRelatedSource()).isEqualTo("https://z.cz/p");
        }

        @Test
        void longSourceWithoutAnyAlphanumericCharacterIsDropped() throws Exception {
            String elements = ext("EAID_C", "typObjektu", tag("zdroj", "-".repeat(60)));

            OntologyData data = read(vocabulary(cls("EAID_C", "C"), elements, ""));

            assertThat(classNamed(data, "C").getSource()).isNull();
        }

        @Test
        void cleanTagValueHandlesNullNotesAndEntities() {
            assertThat(reader.cleanTagValue(null)).isNull();
            assertThat(reader.cleanTagValue("#NOTES#only notes")).isNull();
            assertThat(reader.cleanTagValue("a &lt;b&gt; &amp; &quot;c&quot;&#xA;&#x0A; #NOTES# x"))
                    .isEqualTo("a <b> & \"c\"");
        }
    }

    // ===================================================================== connectors

    @Nested
    class Connectors {

        private final String twoClasses = cls("EAID_A", "A") + cls("EAID_B", "B");
        private final String twoClassExts = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "");

        @Test
        void associationIsRecognisedByStereotypeWhenEaTypeIsMissing() throws Exception {
            String connectors = conn(null, "  má  ", "EAID_A", "EAID_B", "", "typVztahu",
                    tag("popis", "Popis vztahu"))
                    + conn(null, "bez typu", "EAID_A", "EAID_B", null, "typVztahu", "");

            OntologyData data = read(vocabulary(twoClasses, twoClassExts, connectors));

            assertThat(data.getRelationships()).extracting(RelationshipData::getName)
                    .containsExactly("má", "bez typu");
            RelationshipData r = data.getRelationships().get(0);
            assertThat(r.getDomain()).isEqualTo("A");
            assertThat(r.getRange()).isEqualTo("B");
            assertThat(r.getDescription()).isEqualTo("Popis vztahu");
        }

        @Test
        void connectorsThatAreNotVocabularyAssociationsAreIgnored() throws Exception {
            String model = pkg(PKG, "Slovník", twoClasses) + pkg("EAPK_EXT", "Cizí", cls("EAID_X", "X"));
            String elements = ext(PKG, "uml:Package", "slovnikyPackage", "") + twoClassExts
                    + ext("EAID_X", "typObjektu", "");
            String connectors =
                    // wrong stereotype for an association
                    conn(null, "plain", "EAID_A", "EAID_B", "Association", "jiný", "")
                    // no properties at all -> unknown type
                    + conn(null, "untyped", "EAID_A", "EAID_B", null, null, "")
                    // blank ea_type and foreign stereotype -> unknown type
                    + conn(null, "blank", "EAID_A", "EAID_B", "", "jiný", "")
                    // a connector type the reader does not handle
                    + conn(null, "dependency", "EAID_A", "EAID_B", "Dependency", "typVztahu", "")
                    // endpoints outside the vocabulary or unresolvable
                    + conn(null, "foreign source", "EAID_X", "EAID_B", "Association", "typVztahu", "")
                    + conn(null, "foreign target", "EAID_A", "EAID_X", "Association", "typVztahu", "")
                    + conn(null, "dangling", "EAID_A", "EAID_MISSING", "Association", "typVztahu", "")
                    // missing ends
                    + conn(null, "no source", null, "EAID_B", "Association", "typVztahu", "")
                    + conn(null, "no target", "EAID_A", null, "Generalization", null, "");

            OntologyData data = read(xmi(model, elements, connectors, ""));

            assertThat(data.getRelationships()).isEmpty();
            assertThat(data.getHierarchies()).isEmpty();
        }

        @Test
        void associationWithoutAnyConnectorAttributesHasAnEmptyName() throws Exception {
            String connectors = "<connector><source xmi:idref=\"EAID_A\"/><target xmi:idref=\"EAID_B\"/>"
                    + "<properties ea_type=\"Association\" stereotype=\"typVztahu\"/></connector>";

            OntologyData data = read(vocabulary(twoClasses, twoClassExts, connectors));

            assertThat(data.getRelationships()).singleElement().satisfies(r -> {
                assertThat(r.getName()).isEmpty();
                assertThat(r.getDescription()).isNull();
                assertThat(r.getDomain()).isEqualTo("A");
                assertThat(r.getRange()).isEqualTo("B");
            });
        }

        @Test
        void aggregationSetsDomainOnlyForPropertyToClass() throws Exception {
            String classes = twoClasses + cls("EAID_P", "p") + cls("EAID_Q", "q");
            String elements = twoClassExts + ext("EAID_P", "typVlastnosti", "") + ext("EAID_Q", "typVlastnosti", "");
            String connectors = conn(null, "", "EAID_P", "EAID_A", "Aggregation", null, "")
                    + conn(null, "", "EAID_B", "EAID_A", "Aggregation", null, "")
                    + conn(null, "", "EAID_Q", "EAID_P", "Aggregation", null, "");

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(propertyNamed(data, "p").getDomain()).isEqualTo("A");
            assertThat(propertyNamed(data, "q").getDomain()).isNull();
        }
    }

    // ===================================================================== generalizations

    @Nested
    class Generalizations {

        @Test
        void unnamedGeneralizationsGetDefaultRelationshipNames() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B") + cls("EAID_P", "p") + cls("EAID_Q", "q");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "")
                    + ext("EAID_P", "typVlastnosti", "") + ext("EAID_Q", "typVlastnosti", "");
            String connectors = conn(null, " ", "EAID_A", "EAID_B", "Generalization", null, "")
                    + conn(null, "", "EAID_P", "EAID_Q", "Generalization", null, "");

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(classNamed(data, "A").getSuperClass()).isEqualTo("B");
            assertThat(propertyNamed(data, "p").getSuperProperty()).isEqualTo("q");
            assertThat(data.getHierarchies())
                    .extracting(HierarchyData::getSubClass, HierarchyData::getSuperClass,
                            HierarchyData::getRelationshipName, HierarchyData::getRelationshipId)
                    .containsExactlyInAnyOrder(
                            org.assertj.core.groups.Tuple.tuple("A", "B", "rdfs:subClassOf", null),
                            org.assertj.core.groups.Tuple.tuple("p", "q", "rdfs:subPropertyOf", null));
        }

        @Test
        void namedGeneralizationCarriesConnectorMetadata() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "");
            String tags = tag("popis", "Popis generalizace") + tag("definice", "Definice generalizace")
                    + tag("zdroj", "https://x.cz/a;??");
            String connectors = conn("EAID_GEN", "je druhem", "EAID_A", "EAID_B", "Generalization", null, tags);

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(data.getHierarchies()).singleElement().satisfies(h -> {
                assertThat(h.getRelationshipName()).isEqualTo("je druhem");
                assertThat(h.getRelationshipId()).isEqualTo("EAID_GEN");
                assertThat(h.getDescription()).isEqualTo("Popis generalizace");
                assertThat(h.getDefinition()).isEqualTo("Definice generalizace");
                assertThat(h.getSource()).isEqualTo("https://x.cz/a");
            });
        }

        @Test
        void lastGeneralizationWinsAndIsTheOneUsedForEnrichment() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B") + cls("EAID_C", "C");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "")
                    + ext("EAID_C", "typObjektu", "");
            String connectors = conn(null, "first", "EAID_A", "EAID_B", "Generalization", null, "")
                    + conn(null, "second", "EAID_A", "EAID_C", "Generalization", null, "");

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(data.getHierarchies()).singleElement().satisfies(h -> {
                assertThat(h.getSuperClass()).isEqualTo("C");
                assertThat(h.getRelationshipName()).isEqualTo("second");
            });
        }

        @Test
        void generalizationsWithUnknownChildOrBlankParentProduceNoHierarchy() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_NONE", "Bez stereotypu")
                    + cls("EAID_BLANK", "  ") + cls("EAID_P", "p");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_P", "typVlastnosti", "");
            String connectors = conn(null, "", "EAID_NONE", "EAID_A", "Generalization", null, "")
                    + conn(null, "", "EAID_A", "EAID_BLANK", "Generalization", null, "")
                    + conn(null, "", "EAID_P", "EAID_BLANK", "Generalization", null, "");

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(data.getHierarchies()).isEmpty();
            assertThat(classNamed(data, "A").getSuperClass()).isEmpty();
            assertThat(propertyNamed(data, "p").getSuperProperty()).isEmpty();
        }

        @Test
        void subPropertyInheritsDomainOnlyWhenItHasNoneAndTheSuperPropertyHasOne() throws Exception {
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B")
                    + cls("EAID_SUP", "sup") + cls("EAID_SUB", "sub")
                    + cls("EAID_OWN", "own") + cls("EAID_BARE", "bare") + cls("EAID_NODOM", "nodom")
                    + cls("EAID_TOCLASS", "toClass");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "")
                    + Arrays.stream(new String[]{"EAID_SUP", "EAID_SUB", "EAID_OWN", "EAID_BARE", "EAID_NODOM",
                            "EAID_TOCLASS"})
                    .map(id -> ext(id, "typVlastnosti", "")).collect(Collectors.joining());
            String connectors = conn(null, "", "EAID_SUP", "EAID_A", "Aggregation", null, "")
                    + conn(null, "", "EAID_OWN", "EAID_B", "Aggregation", null, "")
                    + conn(null, "", "EAID_SUB", "EAID_SUP", "Generalization", null, "")
                    + conn(null, "", "EAID_OWN", "EAID_SUP", "Generalization", null, "")
                    + conn(null, "", "EAID_BARE", "EAID_NODOM", "Generalization", null, "")
                    + conn(null, "", "EAID_TOCLASS", "EAID_A", "Generalization", null, "");

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(propertyNamed(data, "sub").getDomain()).isEqualTo("A");
            assertThat(propertyNamed(data, "own").getDomain()).isEqualTo("B");
            assertThat(propertyNamed(data, "bare").getDomain()).isNull();
            assertThat(propertyNamed(data, "toClass").getDomain()).isNull();
            assertThat(data.getHierarchies()).hasSize(4);
        }
    }

    @Nested
    class Regressions {

        @Test
        void classOutsideAnyPackageIsSkippedInsteadOfCrashing() throws Exception {
            // A uml:Class directly under uml:Model has no enclosing package; walking up used to reach
            // the Document and throw ClassCastException.
            String model = pkg(PKG, "Slovník", cls("EAID_A", "Uvnitř")) + cls("EAID_OUT", "Venku");
            String elements = ext(PKG, "uml:Package", "slovnikyPackage", "")
                    + ext("EAID_A", "typObjektu", "") + ext("EAID_OUT", "typObjektu", "");

            OntologyData data = read(xmi(model, elements, "", ""));

            assertThat(classNames(data)).containsExactly("Uvnitř");
        }

        @Test
        void connectorEndWithoutIdrefIsIgnoredInsteadOfCrashing() throws Exception {
            // <source/> without xmi:idref used to resolve "" to the root xmi:XMI element.
            String classes = cls("EAID_A", "A") + cls("EAID_B", "B");
            String elements = ext("EAID_A", "typObjektu", "") + ext("EAID_B", "typObjektu", "");
            String connectors = "<connector name=\"vazba\"><source/><target xmi:idref=\"EAID_B\"/>"
                    + "<properties ea_type=\"Association\"/><tags/></connector>";

            OntologyData data = read(vocabulary(classes, elements, connectors));

            assertThat(classNames(data)).containsExactlyInAnyOrder("A", "B");
            assertThat(data.getRelationships()).isEmpty();
        }

        @Test
        void generalizationBetweenNamespaceStereotypedPropertiesIsSubPropertyOf() throws Exception {
            String classes = cls("EAID_P", "p") + cls("EAID_Q", "q");
            String stereotypes = "<Slovniky:typVlastnosti base_Class=\"EAID_P\"/>"
                    + "<Slovniky:typVlastnosti base_Class=\"EAID_Q\"/>";
            String connectors = conn(null, "", "EAID_P", "EAID_Q", "Generalization", null, "");
            String xml = xmi(pkg(PKG, "Slovník", classes),
                    ext(PKG, "uml:Package", "slovnikyPackage", ""), connectors, stereotypes);

            OntologyData data = read(xml);

            assertThat(data.getHierarchies()).singleElement().satisfies(h -> {
                assertThat(h.getSubClass()).isEqualTo("p");
                assertThat(h.getSuperClass()).isEqualTo("q");
                assertThat(h.getRelationshipName()).isEqualTo("rdfs:subPropertyOf");
            });
        }
    }
}
