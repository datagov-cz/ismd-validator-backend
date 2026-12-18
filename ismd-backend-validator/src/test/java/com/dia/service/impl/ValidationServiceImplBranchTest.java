package com.dia.service.impl;

import com.dia.conversion.data.TransformationResult;
import com.dia.enums.ValidationTiming;
import com.dia.validation.config.RuleManager;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.data.ISMDValidationReport;
import com.dia.validation.engine.SHACLRuleEngine;
import com.dia.validation.global.GlobalValidationEngine;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Every validation timing validates the same triples, whether taken directly or round-tripped through an export. */
class ValidationServiceImplBranchTest {

    @ParameterizedTest
    @EnumSource(ValidationTiming.class)
    void eachTiming_validatesAnEquivalentModel(ValidationTiming timing) {
        SHACLRuleEngine shacl = mock(SHACLRuleEngine.class);
        GlobalValidationEngine global = mock(GlobalValidationEngine.class);
        when(shacl.validate(any())).thenReturn(ISMDValidationReport.empty());
        when(global.validate(any())).thenReturn(ISMDValidationReport.empty());
        ValidationServiceImpl service = new ValidationServiceImpl(shacl, global, mock(RuleManager.class),
                new ValidationConfiguration());

        Model source = ModelFactory.createDefaultModel();
        RDFParser.fromString("""
                <https://slovník.gov.cz/a/pojem/x> a <http://www.w3.org/2004/02/skos/core#Concept> ;
                    <http://www.w3.org/2004/02/skos/core#prefLabel> "Osoba"@cs .
                """, Lang.TURTLE).parse(source);
        TransformationResult result = new TransformationResult(null, source, List.of(), "slovnik", "https://slovník.gov.cz/a/");

        ISMDValidationReport report = service.validate(result, timing);

        ArgumentCaptor<Model> validated = ArgumentCaptor.forClass(Model.class);
        verify(shacl).validate(validated.capture());
        assertThat(validated.getValue().isIsomorphicWith(source)).isTrue();
        assertThat(report.results()).isEmpty();
    }
}
