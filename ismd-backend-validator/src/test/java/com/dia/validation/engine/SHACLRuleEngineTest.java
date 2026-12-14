package com.dia.validation.engine;

import com.dia.enums.ErrorCode;
import com.dia.exception.ValidationRunException;
import com.dia.validation.config.RuleManager;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.data.ISMDValidationReport;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.WrappedGraph;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A SHACL run that cannot produce a report fails with its own error code (busy 503, timeout 422, failure 500) and
 * is never turned into an ERROR result, which a caller would read as a finding in the vocabulary.
 */
class SHACLRuleEngineTest {

    private static final String SHAPES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            <https://slovník.gov.cz/shacl/lokální/název> a sh:NodeShape ;
                sh:targetClass skos:Concept ;
                sh:property [ sh:path skos:prefLabel ; sh:minCount 1 ; sh:severity sh:Violation ;
                              sh:message "Pojem nemá název." ] .
            """;

    private final ValidationConfiguration config = new ValidationConfiguration();
    private final RuleManager ruleManager = mock(RuleManager.class);
    private final CountDownLatch release = new CountDownLatch(1);
    private SHACLRuleEngine engine;

    @BeforeEach
    void setUp() {
        config.setPoolSize(1);
        config.setQueueTimeoutMs(200);
        config.setTimeoutMs(200);
        Model shapes = ModelFactory.createDefaultModel();
        RDFParser.fromString(SHAPES, Lang.TURTLE).parse(shapes);
        when(ruleManager.getCombinedEnabledRules()).thenReturn(shapes);
        when(ruleManager.getEnabledRuleNames()).thenReturn(Set.of("local-název-pojmu"));
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        if (engine != null) {
            engine.shutdown();
        }
    }

    @Test
    void realRun_reportsFindings() {
        engine = new SHACLRuleEngine(config, ruleManager);
        Model data = ModelFactory.createDefaultModel();
        RDFParser.fromString("<https://slovník.gov.cz/a/pojem/x> a <http://www.w3.org/2004/02/skos/core#Concept> .",
                Lang.TURTLE).parse(data);

        ISMDValidationReport report = engine.validate(data);

        assertThat(report.getErrorCount()).isEqualTo(1);
        assertThat(report.getErrors().get(0).message()).isEqualTo("Pojem nemá název.");
    }

    @Test
    void runPastTimeout_isValidationTimeout_notAnErrorResult() {
        engine = blockingEngine();

        assertThatThrownBy(() -> engine.validate(ModelFactory.createDefaultModel()))
                .isInstanceOfSatisfying(ValidationRunException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_TIMEOUT));
    }

    @Test
    void timedOutRealRun_stopsAndFreesItsWorker() {
        engine = new SHACLRuleEngine(config, ruleManager);
        // With 2 ms per read, a full run over 5 000 concepts would hold the only worker for over 10 s.
        Graph slow = new SlowGraph(conceptsWithoutLabel(5_000));

        assertThatThrownBy(() -> engine.validate(ModelFactory.createModelForGraph(slow)))
                .isInstanceOfSatisfying(ValidationRunException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_TIMEOUT));

        // The next validation gets the worker within the queue timeout only if the timed-out run stopped.
        config.setQueueTimeoutMs(2_000);
        config.setTimeoutMs(5_000);
        Model small = ModelFactory.createModelForGraph(conceptsWithoutLabel(1));
        assertThat(engine.validate(small).getErrorCount()).isEqualTo(1);
    }

    @Test
    void noFreeWorker_isValidationBusy() throws Exception {
        engine = blockingEngine();
        config.setTimeoutMs(5_000);
        // The only worker is held by the first validation until released.
        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> engine.validate(ModelFactory.createDefaultModel()));
        Thread.sleep(50);

        assertThatThrownBy(() -> engine.validate(ModelFactory.createDefaultModel()))
                .isInstanceOfSatisfying(ValidationRunException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_BUSY));

        release.countDown();
        first.get(5, TimeUnit.SECONDS);
    }

    @Test
    void engineFailure_isValidationEngineFailed() {
        engine = new SHACLRuleEngine(config, ruleManager) {
            @Override
            ISMDValidationReport executeValidation(Model dataModel, Model shapesModel, BooleanSupplier cancelled) {
                throw new IllegalStateException("shapes could not be parsed");
            }
        };

        assertThatThrownBy(() -> engine.validate(ModelFactory.createDefaultModel()))
                .isInstanceOfSatisfying(ValidationRunException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ENGINE_FAILED);
                    assertThat(e.getCause()).hasMessage("shapes could not be parsed");
                });
    }

    @Test
    void noEnabledRule_isAnEmptyReport() {
        when(ruleManager.getCombinedEnabledRules()).thenReturn(ModelFactory.createDefaultModel());
        engine = blockingEngine();

        assertThat(engine.validate(ModelFactory.createDefaultModel()).results()).isEmpty();
    }

    private static Graph conceptsWithoutLabel(int count) {
        Graph g = GraphFactory.createDefaultGraph();
        Node concept = NodeFactory.createURI("http://www.w3.org/2004/02/skos/core#Concept");
        for (int i = 0; i < count; i++) {
            g.add(Triple.create(NodeFactory.createURI("https://slovník.gov.cz/a/pojem/p" + i), RDF.type.asNode(), concept));
        }
        return g;
    }

    /**
     * A graph whose every read costs 2 ms of busy work. It ignores interruption, as Jena SHACL does, so only the
     * engine's cancellation can stop a run over it.
     */
    private static final class SlowGraph extends WrappedGraph {
        SlowGraph(Graph base) {
            super(base);
        }

        @Override
        public ExtendedIterator<Triple> find(Node s, Node p, Node o) {
            spin();
            return super.find(s, p, o);
        }

        @Override
        public ExtendedIterator<Triple> find(Triple t) {
            spin();
            return super.find(t);
        }

        @Override
        public boolean contains(Node s, Node p, Node o) {
            spin();
            return super.contains(s, p, o);
        }

        @Override
        public boolean contains(Triple t) {
            spin();
            return super.contains(t);
        }

        private static void spin() {
            long until = System.nanoTime() + 2_000_000;
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
        }
    }

    /** A run that holds its worker until {@link #release} is counted down, as a heavy SHACL run would. */
    private SHACLRuleEngine blockingEngine() {
        return new SHACLRuleEngine(config, ruleManager) {
            @Override
            ISMDValidationReport executeValidation(Model dataModel, Model shapesModel, BooleanSupplier cancelled) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return ISMDValidationReport.empty();
            }
        };
    }
}
