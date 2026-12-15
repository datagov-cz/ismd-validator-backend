package com.dia.conversion.transformer;

import com.dia.conversion.transformer.OfnDocumentBuilder.SameNameConcept;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.SKOS;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import static com.dia.constants.VocabularyConstants.OFN_NAMESPACE;
import static com.dia.constants.VocabularyConstants.POJEM;

/**
 * Concepts of one converted vocabulary sharing a name in one language. Names are compared without surrounding
 * whitespace, with runs of whitespace as one space and ignoring case, so "Řidič" and "řidič " are the same name.
 * A duplicate is reported with the spelling of the concept whose IRI sorts first.
 */
public final class DuplicateConceptNames {

    private static final Locale CZECH = Locale.forLanguageTag("cs");
    /** Input names are Czech; the builder writes them as {@code cs} labels. */
    private static final String INPUT_LANGUAGE = "cs";

    private DuplicateConceptNames() {
    }

    /**
     * One name used by several concepts. An IRI appears once per concept: concepts the builder left out because
     * their name generated an IRI already in use repeat that IRI.
     */
    public record Duplicate(String name, String language, List<String> conceptIris) {
    }

    /** Whether two input names are the same name. */
    public static boolean sameName(String first, String second) {
        return first != null && second != null && Objects.equals(key("", first), key("", second));
    }

    /** Every name used by more than one concept, in Czech alphabetical order. */
    public static List<Duplicate> find(Model model, List<SameNameConcept> sameNameConcepts) {
        Resource concept = model.createResource(OFN_NAMESPACE + POJEM);
        Map<String, String> firstSpelling = new LinkedHashMap<>();
        Map<String, List<String>> irisByKey = new LinkedHashMap<>();
        List<Resource> concepts = model.listSubjectsWithProperty(RDF.type, concept)
                .filterKeep(Resource::isURIResource).toList();
        concepts.sort(Comparator.comparing(Resource::getURI));
        concepts.forEach(subject -> {
            TreeSet<String> keys = new TreeSet<>();
            for (RDFNode node : subject.listProperties(SKOS.prefLabel).mapWith(Statement::getObject).toList()) {
                if (node.isLiteral()) {
                    Literal label = node.asLiteral();
                    String key = key(label.getLanguage(), label.getLexicalForm());
                    if (key != null && keys.add(key)) {
                        firstSpelling.putIfAbsent(key, normalize(label.getLexicalForm()));
                        irisByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(subject.getURI());
                    }
                }
            }
        });
        sameNameConcepts.forEach(left -> {
            String key = key(INPUT_LANGUAGE, left.name());
            if (key != null) {
                firstSpelling.putIfAbsent(key, normalize(left.name()));
                irisByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(left.iri());
            }
        });
        List<Duplicate> duplicates = new ArrayList<>();
        irisByKey.forEach((key, iris) -> {
            if (iris.size() > 1) {
                String language = key.substring(0, key.indexOf('\u0000'));
                iris.sort(Comparator.naturalOrder());
                duplicates.add(new Duplicate(firstSpelling.get(key), language, List.copyOf(iris)));
            }
        });
        Collator czech = Collator.getInstance(CZECH);
        duplicates.sort(Comparator.comparing(Duplicate::name, czech).thenComparing(Duplicate::language));
        return duplicates;
    }

    private static String key(String language, String name) {
        String normalized = normalize(name);
        if (normalized.isEmpty()) {
            return null;
        }
        return language.toLowerCase(Locale.ROOT) + "\u0000" + normalized.toLowerCase(CZECH);
    }

    private static String normalize(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }
}
