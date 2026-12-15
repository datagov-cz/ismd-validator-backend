package com.dia.conversion.reader.ssp;

import com.dia.conversion.data.*;
import com.dia.conversion.reader.ssp.config.SPARQLConfiguration;
import com.dia.conversion.reader.ssp.data.ConceptData;
import com.dia.conversion.reader.ssp.data.DomainRangeInfo;
import com.dia.conversion.reader.ssp.data.PropertyDomainInfo;
import com.dia.utility.UtilityMethods;
import com.dia.validation.sparql.HttpSparqlExecutor;
import com.dia.validation.sparql.SafeIri;
import com.dia.validation.sparql.SparqlCircuitBreaker;
import com.dia.validation.sparql.SparqlEndpointUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.sparql.exec.http.QuerySendMode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.dia.conversion.reader.ssp.queries.SPARQLQueries.*;

/**
 * Reads a vocabulary published in SSP (slovník.gov.cz) by its IRI.
 *
 * <p>Fails closed: every query runs with the configured timeout behind a circuit breaker shared by all requests,
 * and a query that fails, times out or returns data that cannot be read ends the conversion with
 * {@link SparqlEndpointUnavailableException} (503) instead of leaving its part of the vocabulary empty. No result
 * is not a failure: a query that answers with no rows leaves its part empty, as before.
 *
 * <p>The IRI must pass {@link SafeIri#isSafeHttpIri} (the tool's check), which rejects every character that could
 * break out of the string literals the queries put it in.
 */
@Component
@Slf4j
public class SSPReader {

    public static final String SSP_LABEL = "SSP";

    private final HttpSparqlExecutor executor;
    private final SparqlCircuitBreaker breaker;

    public SSPReader(SPARQLConfiguration config) {
        this.executor = new HttpSparqlExecutor(SSP_LABEL, config.getSparqlEndpoint(), config.getTimeoutMs(),
                QuerySendMode.asPost);
        this.breaker = new SparqlCircuitBreaker(SSP_LABEL,
                config.getCircuitBreaker().getFailureThreshold(),
                config.getCircuitBreaker().getCooldownMs());
    }

    /**
     * @throws IllegalArgumentException            the IRI is not a safe http(s) IRI (400)
     * @throws SparqlEndpointUnavailableException a query failed, timed out or the breaker is open (503)
     */
    public OntologyData readOntology(String ontologyIRI) {
        log.info("Reading SGoV ontology from IRI: {}", ontologyIRI);
        if (!SafeIri.isSafeHttpIri(ontologyIRI)) {
            throw new IllegalArgumentException("IRI slovníku není platné http(s) IRI: " + ontologyIRI);
        }

        VocabularyMetadata metadata = readVocabularyMetadata(ontologyIRI);

        Map<String, ConceptData> ownedConcepts = readSGovOwnedConcepts(ontologyIRI);
        log.info("Found {} owned concepts", ownedConcepts.size());

        Map<String, String> conceptTypes = readSGovConceptTypes(ontologyIRI, ownedConcepts);
        log.info("Found {} concept types", conceptTypes.size());

        Map<String, DomainRangeInfo> relationshipDomainRangeInfo = readRelationshipDomainRangeInfo(ontologyIRI);
        Map<String, PropertyDomainInfo> propertyDomainInfo = readPropertyDomainInfo(ontologyIRI);
        log.info("Found {} relationship domain/range definitions", relationshipDomainRangeInfo.size());
        log.info("Found {} property domain definitions", propertyDomainInfo.size());

        List<HierarchyData> hierarchies = readSGovHierarchies(ontologyIRI);
        log.info("Found {} hierarchy relationships", hierarchies.size());

        List<ClassData> classes = new ArrayList<>();
        List<PropertyData> properties = new ArrayList<>();
        List<RelationshipData> relationships = new ArrayList<>();

        for (Map.Entry<String, ConceptData> entry : ownedConcepts.entrySet()) {
            String conceptIRI = entry.getKey();
            ConceptData concept = entry.getValue();
            String type = conceptTypes.get(conceptIRI);

            if (type == null) {
                log.debug("No type found for concept: {} - {}", conceptIRI, concept.getName());
                continue;
            }
            switch (type) {
                case "https://slovník.gov.cz/základní/pojem/typ-objektu" ->
                        classes.add(convertToClassData(concept, conceptIRI));
                case "https://slovník.gov.cz/základní/pojem/typ-vlastnosti" ->
                        properties.add(convertToPropertyData(concept, conceptIRI, propertyDomainInfo.get(conceptIRI)));
                case "https://slovník.gov.cz/základní/pojem/typ-vztahu" ->
                        relationships.add(convertToRelationshipData(concept, conceptIRI,
                                relationshipDomainRangeInfo.get(conceptIRI)));
                default -> log.debug("Skipping concept with unsupported type: {} - {}", conceptIRI, type);
            }
        }

        long missingDomain = relationships.stream().filter(r -> r.getDomain() == null || r.getDomain().isBlank()).count();
        long missingRange = relationships.stream().filter(r -> r.getRange() == null || r.getRange().isBlank()).count();
        log.info("SGoV ontology conversion completed: {} classes, {} properties, {} relationships "
                        + "(missing domain: {}, missing range: {})",
                classes.size(), properties.size(), relationships.size(), missingDomain, missingRange);

        return OntologyData.builder()
                .vocabularyMetadata(metadata)
                .classes(classes)
                .properties(properties)
                .relationships(relationships)
                .hierarchies(hierarchies)
                .build();
    }

    /** Title and description; with no result, the name is taken from the IRI. */
    public VocabularyMetadata readVocabularyMetadata(String ontologyIRI) {
        String query = String.format("""
            PREFIX dcterms: <http://purl.org/dc/terms/>
            PREFIX owl: <http://www.w3.org/2002/07/owl#>

            SELECT DISTINCT ?title ?description WHERE {
                <%s> a owl:Ontology .
                OPTIONAL { <%s> dcterms:title ?title }
                OPTIONAL { <%s> dcterms:description ?description }
            }
            """, ontologyIRI, ontologyIRI, ontologyIRI);

        VocabularyMetadata metadata = new VocabularyMetadata();
        metadata.setIdentifier(ontologyIRI);
        metadata.setNamespace(ontologyIRI);
        String[] titleAndDescription = select("vocabulary metadata", query, results -> {
            if (!results.hasNext()) {
                return new String[2];
            }
            QuerySolution solution = results.nextSolution();
            return new String[]{getStringValue(solution, "title"), getStringValue(solution, "description")};
        });
        String title = titleAndDescription[0];
        metadata.setName(title != null ? title : UtilityMethods.extractNameFromIRI(ontologyIRI));
        metadata.setDescription(titleAndDescription[1]);
        log.debug("Vocabulary metadata: name='{}', description='{}'", metadata.getName(), metadata.getDescription());
        return metadata;
    }

    /** The simple query first; with no result the owned-concepts query, then the comprehensive one. */
    public Map<String, ConceptData> readSGovOwnedConcepts(String namespace) {
        Map<String, ConceptData> concepts = executeSimpleConceptsQuery(namespace);
        if (concepts.isEmpty()) {
            log.debug("Simple concepts query returned no results, trying SGoV owned concepts query");
            concepts = executeSGovConceptsQuery(namespace, SGOV_OWNED_CONCEPTS_ONLY_QUERY);
            if (concepts.isEmpty()) {
                log.debug("Owned concepts query returned no results, trying comprehensive query");
                concepts = executeSGovConceptsQuery(namespace, SGOV_COMPREHENSIVE_CONCEPTS_QUERY);
            }
        }
        return concepts;
    }

    public Map<String, String> readSGovConceptTypes(String namespace, Map<String, ConceptData> ownedConcepts) {
        Map<String, String> conceptTypes = select("model elements",
                String.format(SGOV_MODEL_ELEMENTS_QUERY, namespace), results -> {
                    Map<String, String> types = new HashMap<>();
                    while (results.hasNext()) {
                        QuerySolution solution = results.nextSolution();
                        String element = iri(solution, "element");
                        String type = iri(solution, "type");
                        if (element != null && type != null) {
                            types.put(element, type);
                        } else {
                            skipRow("model elements", solution);
                        }
                    }
                    return types;
                });
        long untyped = ownedConcepts.keySet().stream().filter(iri -> !conceptTypes.containsKey(iri)).count();
        log.debug("Found {} concept types, {} concepts without an explicit type are skipped",
                conceptTypes.size(), untyped);
        return conceptTypes;
    }

    public Map<String, DomainRangeInfo> readRelationshipDomainRangeInfo(String namespace) {
        return select("relationship domain and range",
                String.format(SGOV_SIMPLE_DOMAIN_RANGE_QUERY, namespace), results -> {
                    Map<String, DomainRangeInfo> domainRangeMap = new HashMap<>();
                    while (results.hasNext()) {
                        QuerySolution solution = results.nextSolution();
                        String relationship = iri(solution, "relationship");
                        if (relationship == null) {
                            skipRow("relationship domain and range", solution);
                            continue;
                        }
                        DomainRangeInfo info = new DomainRangeInfo();
                        info.setDomain(iri(solution, "domain"));
                        info.setRange(iri(solution, "range"));
                        domainRangeMap.put(relationship, info);
                    }
                    return domainRangeMap;
                });
    }

    public Map<String, PropertyDomainInfo> readPropertyDomainInfo(String namespace) {
        return select("property domain",
                String.format(SGOV_PROPERTY_DOMAIN_QUERY, namespace), results -> {
                    Map<String, PropertyDomainInfo> propertyDomainMap = new HashMap<>();
                    while (results.hasNext()) {
                        QuerySolution solution = results.nextSolution();
                        String property = iri(solution, "property");
                        if (property == null) {
                            skipRow("property domain", solution);
                            continue;
                        }
                        PropertyDomainInfo info = new PropertyDomainInfo();
                        info.setDomain(iri(solution, "domain"));
                        info.setDomainLabel(getStringValue(solution, "domainLabel"));
                        propertyDomainMap.put(property, info);
                    }
                    return propertyDomainMap;
                });
    }

    public List<HierarchyData> readSGovHierarchies(String namespace) {
        return select("hierarchy",
                String.format(SGOV_OWL_SPECIALIZATION_HIERARCHY_QUERY, namespace), results -> {
                    List<HierarchyData> hierarchies = new ArrayList<>();
                    while (results.hasNext()) {
                        QuerySolution solution = results.nextSolution();
                        String childIRI = iri(solution, "child");
                        String parentIRI = iri(solution, "parent");
                        if (childIRI == null || parentIRI == null) {
                            skipRow("hierarchy", solution);
                            continue;
                        }
                        String childLabel = getStringValue(solution, "childLabel");
                        String parentLabel = getStringValue(solution, "parentLabel");

                        HierarchyData hierarchyData = new HierarchyData();
                        hierarchyData.setSubClass(childLabel != null ? childLabel : UtilityMethods.extractNameFromIRI(childIRI));
                        hierarchyData.setSuperClass(parentLabel != null ? parentLabel : UtilityMethods.extractNameFromIRI(parentIRI));
                        hierarchyData.setSuperClassIRI(parentIRI);
                        hierarchyData.setRelationshipId(childIRI);
                        hierarchyData.setRelationshipName("rdfs:subClassOf");

                        if (hierarchyData.hasValidData()) {
                            hierarchies.add(hierarchyData);
                        } else {
                            log.warn("Skipping invalid hierarchy data: child={}, parent={}", childIRI, parentIRI);
                        }
                    }
                    return hierarchies;
                });
    }

    /** One SELECT through the breaker; a failure, a timeout or an open breaker propagates (fail closed). */
    private <T> T select(String operation, String query, Function<ResultSet, T> mapper) {
        log.debug("SSP {} query:\n{}", operation, query);
        return breaker.call(() -> executor.select("SSP " + operation, query, mapper));
    }

    /**
     * The IRI bound to {@code varName}, or null when it is unbound or bound to a literal or blank node. Rows are
     * read with this rather than {@code getResource}, which throws on a literal: a malformed row in one vocabulary
     * must not surface as an SSP outage, nor count toward the breaker every request shares.
     */
    private static String iri(QuerySolution solution, String varName) {
        RDFNode node = solution.get(varName);
        return node != null && node.isURIResource() ? node.asResource().getURI() : null;
    }

    private static void skipRow(String operation, QuerySolution solution) {
        log.warn("SSP {}: skipping a row without the expected IRIs: {}", operation, solution);
    }

    private String getStringValue(QuerySolution solution, String varName) {
        if (solution.contains(varName)) {
            RDFNode node = solution.get(varName);
            if (node.isLiteral()) {
                return node.asLiteral().getString();
            } else if (node.isResource()) {
                return node.asResource().getURI();
            }
        }
        return null;
    }

    private Map<String, ConceptData> executeSGovConceptsQuery(String namespace, String queryTemplate) {
        return select("concepts", String.format(queryTemplate, namespace), results -> {
            Map<String, ConceptData> concepts = new HashMap<>();
            while (results.hasNext()) {
                QuerySolution solution = results.nextSolution();
                boolean isOwned = true;
                if (solution.contains("isOwned")) {
                    RDFNode ownedNode = solution.get("isOwned");
                    if (ownedNode.isLiteral()) {
                        String value = ownedNode.asLiteral().getString();
                        isOwned = "1".equals(value) || "true".equals(value);
                    }
                }
                if (isOwned) {
                    addConcept(concepts, solution);
                }
            }
            return concepts;
        });
    }

    private Map<String, ConceptData> executeSimpleConceptsQuery(String namespace) {
        return select("concepts", String.format(SIMPLE_VOCABULARY_CONCEPTS_QUERY, namespace), results -> {
            Map<String, ConceptData> concepts = new HashMap<>();
            while (results.hasNext()) {
                addConcept(concepts, results.nextSolution());
            }
            return concepts;
        });
    }

    /** One result row: a concept may span several rows (one per OPTIONAL combination). */
    private void addConcept(Map<String, ConceptData> concepts, QuerySolution solution) {
        String conceptIRI = iri(solution, "concept");
        if (conceptIRI == null) {
            skipRow("concepts", solution);
            return;
        }
        String prefLabel = getStringValue(solution, "prefLabel");
        String altLabel = getStringValue(solution, "altLabel");

        ConceptData concept = concepts.computeIfAbsent(conceptIRI, k -> new ConceptData());
        concept.setIri(conceptIRI);
        concept.setName(prefLabel != null ? prefLabel : UtilityMethods.extractNameFromIRI(conceptIRI));
        concept.setDefinition(getStringValue(solution, "definition"));
        concept.setSource(getStringValue(solution, "source"));
        concept.setNote(getStringValue(solution, "scopeNote"));
        concept.addBroader(iri(solution, "broader"));
        if (altLabel != null) {
            concept.addAlternativeName(altLabel);
        }
    }

    ClassData convertToClassData(ConceptData concept, String conceptIRI) {
        ClassData classData = new ClassData();
        classData.setName(concept.getName());
        classData.setDefinition(concept.getDefinition());
        classData.setIdentifier(conceptIRI);
        classData.setSource(concept.getSource());

        if (!concept.getAlternativeNames().isEmpty()) {
            classData.setAlternativeName(String.join(";", concept.getAlternativeNames()));
        }
        classData.setBroaderConcepts(new ArrayList<>(concept.getBroader()));

        String name = concept.getName().toLowerCase();
        if (name.contains("subjekt") || name.contains("osoba")) {
            classData.setType("Subjekt práva");
        } else if (name.contains("objekt")) {
            classData.setType("Objekt práva");
        }

        return classData;
    }

    PropertyData convertToPropertyData(ConceptData concept, String conceptIRI, PropertyDomainInfo domainInfo) {
        PropertyData propertyData = new PropertyData();
        propertyData.setName(concept.getName());
        propertyData.setDefinition(concept.getDefinition());
        propertyData.setIdentifier(conceptIRI);
        propertyData.setSource(concept.getSource());

        if (!concept.getAlternativeNames().isEmpty()) {
            propertyData.setAlternativeName(String.join(";", concept.getAlternativeNames()));
        }
        propertyData.setBroaderConcepts(new ArrayList<>(concept.getBroader()));

        if (domainInfo != null) {
            if (domainInfo.getDomain() != null) {
                propertyData.setDomain(domainInfo.getDomain());
                log.debug("Set property domain: {} -> {}", conceptIRI, domainInfo.getDomain());
            }
            if (domainInfo.getDomainLabel() != null) {
                log.debug("Property domain label: {} -> {}", conceptIRI, domainInfo.getDomainLabel());
            }
        }
        
        return propertyData;
    }

    RelationshipData convertToRelationshipData(ConceptData concept, String conceptIRI, DomainRangeInfo domainRange) {
        RelationshipData relationshipData = new RelationshipData();
        relationshipData.setName(concept.getName());
        relationshipData.setDefinition(concept.getDefinition());
        relationshipData.setIdentifier(conceptIRI);
        relationshipData.setSource(concept.getSource());

        if (!concept.getAlternativeNames().isEmpty()) {
            relationshipData.setAlternativeName(String.join(";", concept.getAlternativeNames()));
        }
        relationshipData.setBroaderConcepts(new ArrayList<>(concept.getBroader()));

        if (domainRange != null) {
            log.info("PROCESSING DOMAIN/RANGE: {} -> domainRange.domain={}, domainRange.range={}",
                    conceptIRI, domainRange.getDomain(), domainRange.getRange());
            if (domainRange.getDomain() != null) {
                String extractedDomain = domainRange.getDomain();
                relationshipData.setDomain(extractedDomain);
                log.info("SET DOMAIN: {} -> '{}' (from {})", conceptIRI, extractedDomain, domainRange.getDomain());
            }
            if (domainRange.getRange() != null) {
                String extractedRange = domainRange.getRange();
                relationshipData.setRange(extractedRange);
                log.info("SET RANGE: {} -> '{}' (from {})", conceptIRI, extractedRange, domainRange.getRange());
            }
        } else {
            log.info("NO DOMAIN/RANGE INFO: {} -> domainRange is null", conceptIRI);
        }

        return relationshipData;
    }
    
}