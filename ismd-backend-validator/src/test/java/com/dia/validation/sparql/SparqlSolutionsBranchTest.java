package com.dia.validation.sparql;

import org.apache.jena.query.QuerySolutionMap;
import org.apache.jena.rdf.model.ResourceFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SparqlSolutionsBranchTest {

    private static QuerySolutionMap solution() {
        QuerySolutionMap sol = new QuerySolutionMap();
        sol.add("iri", ResourceFactory.createResource("https://slovník.gov.cz/a"));
        sol.add("blank", ResourceFactory.createResource());
        sol.add("tagged", ResourceFactory.createLangLiteral("Osoba", "cs"));
        sol.add("plain", ResourceFactory.createPlainLiteral("Osoba"));
        return sol;
    }

    @Test
    void resourceUri() {
        QuerySolutionMap sol = solution();
        assertThat(SparqlSolutions.resourceUri(sol, "iri")).isEqualTo("https://slovník.gov.cz/a");
        assertThat(SparqlSolutions.resourceUri(sol, "blank")).as("blank node has no URI").isNull();
        assertThat(SparqlSolutions.resourceUri(sol, "tagged")).as("literal is not a resource").isNull();
        assertThat(SparqlSolutions.resourceUri(sol, "unbound")).isNull();
    }

    @Test
    void literalString() {
        QuerySolutionMap sol = solution();
        assertThat(SparqlSolutions.literalString(sol, "tagged")).isEqualTo("Osoba");
        assertThat(SparqlSolutions.literalString(sol, "plain")).isEqualTo("Osoba");
        assertThat(SparqlSolutions.literalString(sol, "iri")).as("resource is not a literal").isNull();
        assertThat(SparqlSolutions.literalString(sol, "unbound")).isNull();
    }

    @Test
    void literalLang() {
        QuerySolutionMap sol = solution();
        assertThat(SparqlSolutions.literalLang(sol, "tagged")).isEqualTo("cs");
        assertThat(SparqlSolutions.literalLang(sol, "plain")).as("untagged is its own bucket").isEmpty();
        assertThat(SparqlSolutions.literalLang(sol, "iri")).isNull();
        assertThat(SparqlSolutions.literalLang(sol, "unbound")).isNull();
    }
}
