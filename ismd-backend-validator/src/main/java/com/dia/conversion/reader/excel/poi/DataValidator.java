package com.dia.conversion.reader.excel.poi;

import com.dia.conversion.data.*;
import com.dia.exception.ExcelReadingException;
import com.dia.exception.MissingVocabularyNameException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Checks the parsed workbook before it is converted. Every message names the sheet and the concept to correct.
 */
public class DataValidator {

    private static final String CLASS_SHEET = "Subjekty a objekty práva";

    /**
     * @param invalidClassTypes classes left out for a type other than "Subjekt práva" / "Objekt práva", by name,
     *                          with the type they had; an empty type is {@code ""}
     */
    public void validateOntologyData(OntologyData data, Map<String, String> invalidClassTypes)
            throws ExcelReadingException {
        validateVocabularyMetadata(data.getVocabularyMetadata());
        validateClasses(data.getClasses());
        validateProperties(data.getProperties());
        validateRelationships(data.getRelationships());
        validateReferences(data, invalidClassTypes);
    }

    private void validateVocabularyMetadata(VocabularyMetadata metadata) {
        if (metadata.getName() == null || metadata.getName().trim().isEmpty()) {
            throw new MissingVocabularyNameException(
                    "Slovník nemá vyplněný název (list „Slovník“, řádek „Název slovníku“).");
        }
    }

    private void validateClasses(List<ClassData> classes) throws ExcelReadingException {
        for (ClassData classData : classes) {
            if (classData.getName() == null || classData.getName().trim().isEmpty()) {
                throw new ExcelReadingException("Na listu „" + CLASS_SHEET + "“ je pojem bez názvu.");
            }
        }
    }

    private void validateProperties(List<PropertyData> properties) throws ExcelReadingException {
        for (PropertyData property : properties) {
            if (property.getName() == null || property.getName().trim().isEmpty()) {
                throw new ExcelReadingException("Na listu „Vlastnosti“ je vlastnost bez názvu.");
            }
        }
    }

    private void validateRelationships(List<RelationshipData> relationships) throws ExcelReadingException {
        for (RelationshipData relationship : relationships) {
            if (relationship.getName() == null || relationship.getName().trim().isEmpty()) {
                throw new ExcelReadingException("Na listu „Vztahy“ je vztah bez názvu.");
            }
            if (relationship.getDomain() == null || relationship.getDomain().trim().isEmpty()) {
                throw new ExcelReadingException("Vztah „" + relationship.getName()
                        + "“ (list „Vztahy“) nemá vyplněný subjekt nebo objekt práva, ze kterého vede.");
            }
            if (relationship.getRange() == null || relationship.getRange().trim().isEmpty()) {
                throw new ExcelReadingException("Vztah „" + relationship.getName()
                        + "“ (list „Vztahy“) nemá vyplněný subjekt nebo objekt práva, do kterého vede.");
            }
        }
    }

    private void validateReferences(OntologyData data, Map<String, String> invalidClassTypes)
            throws ExcelReadingException {
        Set<String> classNames = data.getClasses().stream()
                .map(ClassData::getName)
                .collect(Collectors.toSet());

        for (PropertyData property : data.getProperties()) {
            String domain = property.getDomain();
            if (domain != null && !domain.isEmpty() && !classNames.contains(domain)) {
                throw new ExcelReadingException("Vlastnost „" + property.getName() + "“ (list „Vlastnosti“) patří k "
                        + missingClass(domain, invalidClassTypes));
            }
        }

        for (RelationshipData relationship : data.getRelationships()) {
            if (!classNames.contains(relationship.getDomain())) {
                throw new ExcelReadingException("Vztah „" + relationship.getName() + "“ (list „Vztahy“) vede z "
                        + missingClass(relationship.getDomain(), invalidClassTypes));
            }
        }
    }

    private static String missingClass(String name, Map<String, String> invalidClassTypes) {
        String type = invalidClassTypes.get(name);
        if (type != null && type.isEmpty()) {
            return "pojmu „" + name + "“, který nemá na listu „" + CLASS_SHEET + "“ vyplněný typ. Vyplňte typ "
                    + "„Subjekt práva“ nebo „Objekt práva“.";
        }
        if (type != null) {
            return "pojmu „" + name + "“, který má na listu „" + CLASS_SHEET + "“ neplatný typ „" + type
                    + "“. Povolený typ je „Subjekt práva“ nebo „Objekt práva“.";
        }
        return "pojmu „" + name + "“, který na listu „" + CLASS_SHEET + "“ není.";
    }
}
