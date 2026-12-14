package com.dia.validation.engine;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.WrappedGraph;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;

import java.util.function.BooleanSupplier;

/**
 * Read view of a data graph that stops a SHACL run once it is cancelled.
 *
 * <p>Jena SHACL does not observe thread interruption, so a run that timed out would keep its worker until it
 * finished. Every read the validator makes, including those of {@code sh:sparql} constraints, goes through
 * {@code find} and {@code contains}, and every triple it reads comes from an iterator {@code find} returned. Each of
 * those checks {@code cancelled} and throws {@link Cancelled} once it is true, so the run ends at its next read.
 */
final class CancellableGraph extends WrappedGraph {

    private final BooleanSupplier cancelled;

    CancellableGraph(Graph base, BooleanSupplier cancelled) {
        super(base);
        this.cancelled = cancelled;
    }

    @Override
    public ExtendedIterator<Triple> find(Triple triple) {
        check();
        return new CancellableIterator(super.find(triple));
    }

    @Override
    public ExtendedIterator<Triple> find(Node s, Node p, Node o) {
        check();
        return new CancellableIterator(super.find(s, p, o));
    }

    @Override
    public boolean contains(Node s, Node p, Node o) {
        check();
        return super.contains(s, p, o);
    }

    @Override
    public boolean contains(Triple triple) {
        check();
        return super.contains(triple);
    }

    private void check() {
        if (cancelled.getAsBoolean()) {
            throw new Cancelled();
        }
    }

    /** Thrown on the worker thread when the run was cancelled. Nobody waits for its result any more. */
    static final class Cancelled extends RuntimeException {
        Cancelled() {
            super("SHACL validation cancelled", null, false, false);
        }
    }

    private final class CancellableIterator extends WrappedIterator<Triple> {
        CancellableIterator(ExtendedIterator<Triple> base) {
            super(base, true);
        }

        @Override
        public boolean hasNext() {
            check();
            return super.hasNext();
        }

        @Override
        public Triple next() {
            check();
            return super.next();
        }

        @Override
        public void forEachRemaining(java.util.function.Consumer<? super Triple> action) {
            while (hasNext()) {
                action.accept(next());
            }
        }
    }
}
