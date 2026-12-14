package com.dia.validation.engine;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CancellableGraphTest {

    private static final Node S = NodeFactory.createURI("https://example.org/s");
    private static final Node P = NodeFactory.createURI("https://example.org/p");

    private final AtomicBoolean cancelled = new AtomicBoolean();

    @Test
    void notCancelled_readsLikeTheBaseGraph() {
        Graph graph = new CancellableGraph(base(3), cancelled::get);

        assertThat(graph.find(S, P, Node.ANY).toList()).hasSize(3);
        assertThat(graph.contains(S, P, literal(1))).isTrue();
        assertThat(graph.size()).isEqualTo(3);
    }

    @Test
    void cancelled_findAndContainsThrow() {
        Graph graph = new CancellableGraph(base(3), cancelled::get);
        cancelled.set(true);

        assertThatThrownBy(() -> graph.find(S, P, Node.ANY)).isInstanceOf(CancellableGraph.Cancelled.class);
        assertThatThrownBy(() -> graph.find(Triple.create(S, P, Node.ANY))).isInstanceOf(CancellableGraph.Cancelled.class);
        assertThatThrownBy(() -> graph.contains(S, P, literal(1))).isInstanceOf(CancellableGraph.Cancelled.class);
        assertThatThrownBy(() -> graph.contains(Triple.create(S, P, literal(1)))).isInstanceOf(CancellableGraph.Cancelled.class);
    }

    @Test
    void cancelledMidIteration_iteratorThrowsAtNextRead() {
        Graph graph = new CancellableGraph(base(3), cancelled::get);
        ExtendedIterator<Triple> it = graph.find(S, P, Node.ANY);
        it.next();
        cancelled.set(true);

        assertThatThrownBy(it::hasNext).isInstanceOf(CancellableGraph.Cancelled.class);
        assertThatThrownBy(it::next).isInstanceOf(CancellableGraph.Cancelled.class);
    }

    @Test
    void cancelledDuringForEachRemaining_stops() {
        Graph graph = new CancellableGraph(base(5), cancelled::get);
        List<Triple> seen = new ArrayList<>();

        assertThatThrownBy(() -> graph.find(S, P, Node.ANY).forEachRemaining(t -> {
            seen.add(t);
            cancelled.set(true);
        })).isInstanceOf(CancellableGraph.Cancelled.class);
        assertThat(seen).hasSize(1);
    }

    @Test
    void cancelled_sparqlOverTheGraphStops() {
        // sh:sparql constraints query the data graph through ARQ: those reads stop too.
        Graph graph = new CancellableGraph(base(3), cancelled::get);
        cancelled.set(true);

        assertThatThrownBy(() -> {
            try (QueryExecution qe = QueryExecution.create()
                    .query("SELECT * { ?s ?p ?o }")
                    .model(ModelFactory.createModelForGraph(graph))
                    .build()) {
                qe.execSelect().forEachRemaining(row -> { });
            }
        }).isInstanceOf(CancellableGraph.Cancelled.class);
    }

    private static Graph base(int count) {
        Graph g = GraphFactory.createDefaultGraph();
        for (int i = 1; i <= count; i++) {
            g.add(Triple.create(S, P, literal(i)));
        }
        return g;
    }

    private static Node literal(int i) {
        return NodeFactory.createLiteralString("v" + i);
    }
}
