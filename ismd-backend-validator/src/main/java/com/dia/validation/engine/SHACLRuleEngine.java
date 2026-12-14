package com.dia.validation.engine;

import com.dia.exception.ValidationRunException;
import com.dia.validation.ValidationResult;
import com.dia.validation.ValidationSeverity;
import com.dia.validation.config.RuleManager;
import com.dia.validation.config.ValidationConfiguration;
import com.dia.validation.data.ISMDValidationReport;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.ValidationReport;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.shacl.validation.Severity;
import org.apache.jena.sparql.path.Path;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

@Component
@Slf4j
public class SHACLRuleEngine {

    private static final String LOCAL_SHACL_BASE_URI = "https://slovník.gov.cz/shacl/lokální/";
    private static final String GLOBAL_SHACL_BASE_URI = "https://slovník.gov.cz/shacl/globální/";

    private final ValidationConfiguration config;
    private final RuleManager ruleManager;
    private final ExecutorService executorService;

    @Autowired
    public SHACLRuleEngine(ValidationConfiguration config, RuleManager ruleManager) {
        this.config = config;
        this.ruleManager = ruleManager;
        int poolSize = config.getPoolSize() > 0
                ? config.getPoolSize()
                : Math.max(2, Runtime.getRuntime().availableProcessors());
        AtomicInteger threadNo = new AtomicInteger();
        this.executorService = Executors.newFixedThreadPool(poolSize, r -> {
            Thread t = new Thread(r, "shacl-validation-" + threadNo.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        log.info("SHACL validation pool size: {}", poolSize);
    }

    @PreDestroy
    void shutdown() {
        executorService.shutdownNow();
    }

    /**
     * Validates {@code dataModel} against the enabled local rules.
     *
     * @throws ValidationRunException when no report can be made: no worker was free in time, the run took too
     *                                long, or the engine failed. Never turned into a result of the report.
     */
    public ISMDValidationReport validate(Model dataModel) {
        log.info("Starting SHACL validation with {} enabled rules: {}",
                ruleManager.getEnabledRuleNames().size(), ruleManager.getEnabledRuleNames().toString());

        Instant startTime = Instant.now();
        Model shapesModel = ruleManager.getCombinedEnabledRules();
        if (shapesModel.isEmpty()) {
            log.warn("No enabled validation rules found");
            return ISMDValidationReport.empty();
        }

        ISMDValidationReport report = executeValidationWithTimeout(dataModel, shapesModel);

        long durationMs = java.time.Duration.between(startTime, Instant.now()).toMillis();
        log.info("SHACL validation completed in {}ms. Results: {} errors, {} warnings, {} info",
                durationMs, report.getErrorCount(), report.getWarningCount(), report.getInfoCount());
        return report;
    }

    private ISMDValidationReport executeValidationWithTimeout(Model dataModel, Model shapesModel) {
        // The timeout covers execution only: time spent queued behind other validations is bounded separately,
        // so a busy server reports "busy" instead of timing out work that never started.
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean cancelled = new AtomicBoolean();
        Future<ISMDValidationReport> future;
        try {
            future = executorService.submit(() -> {
                started.countDown();
                try {
                    return executeValidation(dataModel, shapesModel, cancelled::get);
                } catch (CancellableGraph.Cancelled e) {
                    log.info("Timed-out SHACL validation stopped, worker freed");
                    throw e;
                }
            });
        } catch (RejectedExecutionException e) {
            throw ValidationRunException.failed(e);
        }

        try {
            if (!started.await(config.getQueueTimeoutMs(), TimeUnit.MILLISECONDS)) {
                cancelled.set(true);
                future.cancel(false);
                log.warn("SHACL validation did not start within {}ms: all workers busy", config.getQueueTimeoutMs());
                throw ValidationRunException.busy(config.getQueueTimeoutMs());
            }
            return future.get(config.getTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // Jena SHACL does not observe interruption: the flag stops the run at its next read of the data graph.
            cancelled.set(true);
            future.cancel(true);
            log.warn("SHACL validation timed out after {}ms", config.getTimeoutMs());
            throw ValidationRunException.timedOut(config.getTimeoutMs());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelled.set(true);
            future.cancel(true);
            throw ValidationRunException.failed(e);
        } catch (ExecutionException e) {
            log.error("SHACL validation failed", e.getCause());
            throw ValidationRunException.failed(e.getCause());
        }
    }

    /**
     * One SHACL run on a worker thread. The data graph is read through a {@link CancellableGraph}, so the run stops
     * once {@code cancelled} turns true. Package-private so tests can stand in a slow or failing run.
     */
    ISMDValidationReport executeValidation(Model dataModel, Model shapesModel, BooleanSupplier cancelled) {
        log.debug("Executing SHACL validation. Data model: {} triples, Shapes model: {} triples",
                dataModel.size(), shapesModel.size());

        Graph dataGraph = new CancellableGraph(dataModel.getGraph(), cancelled);
        Graph shapesGraph = shapesModel.getGraph();

        org.apache.jena.shacl.Shapes shapes = org.apache.jena.shacl.Shapes.parse(shapesGraph);
        ValidationReport jenaReport = ShaclValidator.get().validate(shapes, dataGraph);
        return convertValidationReport(jenaReport);
    }

    private ISMDValidationReport convertValidationReport(ValidationReport jenaReport) {
        List<ValidationResult> results = new ArrayList<>();

        try {
            jenaReport.getEntries().forEach(entry -> {
                try {
                    ValidationResult result = convertValidationEntry(entry);
                    results.add(result);
                } catch (Exception e) {
                    log.warn("Failed to convert validation entry: {}", e.getMessage());
                    log.debug("Entry details: {}", entry.toString());
                }
            });
        } catch (Exception e) {
            log.error("Failed to get validation entries", e);
            return handleValidationReportAlternative(jenaReport);
        }

        log.debug("Converted {} validation entries.",
                results.size());

        return new ISMDValidationReport(results, Instant.now());
    }

    private ISMDValidationReport handleValidationReportAlternative(ValidationReport jenaReport) {
        try {
            boolean isValid = jenaReport.conforms();

            if (isValid) {
                log.info("Validation passed, no entries to process");
                return new ISMDValidationReport(new ArrayList<>(), Instant.now());
            } else {
                log.warn("Validation failed but could not extract detailed entries");
                ValidationResult errorResult = new ValidationResult(
                        ValidationSeverity.ERROR,
                        "Validation failed - unable to extract detailed results",
                        "system-error",
                        null,
                        null,
                        null
                );
                return new ISMDValidationReport(
                        List.of(errorResult),
                        Instant.now()
                );
            }
        } catch (Exception e) {
            log.error("Complete failure processing validation report", e);
            return ISMDValidationReport.error("Failed to process validation report: " + e.getMessage());
        }
    }

    private ValidationResult convertValidationEntry(ReportEntry entry) {
        try {
            ValidationSeverity severity = extractSeverity(entry);
            String message = extractMessage(entry);
            String focusNodeUri = extractFocusNodeUri(entry);
            String resultPathUri = extractResultPathUri(entry);
            String ruleName = extractRuleNameFromEntry(entry);
            String valueString = extractValueString(entry);

            return new ValidationResult(
                    severity,
                    message,
                    ruleName,
                    focusNodeUri,
                    resultPathUri,
                    valueString
            );

        } catch (Exception e) {
            log.error("Failed to convert validation entry", e);
            return createErrorResult("Failed to process validation result: " + e.getMessage());
        }
    }

    private ValidationSeverity extractSeverity(ReportEntry entry) {
        try {
            return entry.severity() != null ? convertSeverity(entry.severity()) : ValidationSeverity.INFO;
        } catch (Exception e) {
            log.debug("Could not extract severity: {}", e.getMessage());
            return ValidationSeverity.INFO;
        }
    }

    private String extractMessage(ReportEntry entry) {
        try {
            String message = entry.message();
            return (message != null && !message.trim().isEmpty()) ? message : "Validation constraint violation";
        } catch (Exception e) {
            log.debug("Could not extract message: {}", e.getMessage());
            return "Validation constraint violation";
        }
    }

    private String extractFocusNodeUri(ReportEntry entry) {
        try {
            Node focusNode = entry.focusNode();
            return nodeToUri(focusNode);
        } catch (Exception e) {
            log.debug("Could not extract focus node: {}", e.getMessage());
            return null;
        }
    }

    private String extractResultPathUri(ReportEntry entry) {
        try {
            Path resultPath = entry.resultPath();
            return pathToUri(resultPath);
        } catch (Exception e) {
            log.debug("Could not extract result path: {}", e.getMessage());
            return null;
        }
    }

    private String extractRuleNameFromEntry(ReportEntry entry) {
        try {
            Node sourceShape = entry.source();
            if (sourceShape != null && sourceShape.isURI()) {
                String shapeUri = sourceShape.getURI();

                if (shapeUri.startsWith("https://slovník.gov.cz/shacl/")) {
                    return shapeUri;
                }
            }
        } catch (Exception e) {
            log.debug("Error extracting rule IRI: {}", e.getMessage());
        }

        return GLOBAL_SHACL_BASE_URI + "unknown-rule";
    }


    private String extractValueString(ReportEntry entry) {
        try {
            Node valueNode = entry.value();
            return nodeToString(valueNode);
        } catch (Exception e) {
            log.debug("Could not extract value: {}", e.getMessage());
            return null;
        }
    }

    private ValidationResult createErrorResult(String errorMessage) {
        return new ValidationResult(
                ValidationSeverity.ERROR,
                errorMessage,
                "conversion-error",
                null,
                null,
                null
        );
    }

    private String nodeToUri(Node node) {
        if (node == null) {
            return null;
        }
        if (node.isURI()) {
            return node.getURI();
        }
        return node.toString();
    }

    private String pathToUri(Path path) {
        if (path == null) {
            return null;
        }
        return path.toString();
    }

    private String nodeToString(Node node) {
        if (node == null) {
            return null;
        }

        if (node.isLiteral()) {
            return node.getLiteralLexicalForm();
        } else if (node.isURI()) {
            return node.getURI();
        } else {
            return node.toString();
        }
    }

    private ValidationSeverity convertSeverity(Severity severity) {
        if (severity == null) {
            return ValidationSeverity.INFO;
        }

        try {
            if (severity == Severity.Violation) {
                return ValidationSeverity.ERROR;
            } else if (severity == Severity.Warning) {
                return ValidationSeverity.WARNING;
            } else if (severity == Severity.Info) {
                return ValidationSeverity.INFO;
            } else {
                log.debug("Unknown severity: {}, defaulting to INFO", severity);
                return ValidationSeverity.INFO;
            }
        } catch (Exception e) {
            log.debug("Error converting severity: {}, defaulting to INFO", e.getMessage());
            return ValidationSeverity.INFO;
        }
    }

    public ISMDValidationReport validateWithRules(Model dataModel, List<String> ruleNames) {
        log.info("Starting targeted SHACL validation with {} specific rules", ruleNames.size());

        try {
            Model shapesModel = combineSpecificRules(ruleNames);

            if (shapesModel.isEmpty()) {
                log.warn("No valid rules found for names: {}", ruleNames);
                return ISMDValidationReport.empty();
            }

            return executeValidationWithTimeout(dataModel, shapesModel);

        } catch (ValidationRunException e) {
            throw e;
        } catch (Exception e) {
            log.error("Targeted SHACL validation failed", e);
            throw ValidationRunException.failed(e);
        }
    }

    private Model combineSpecificRules(List<String> ruleNames) {
        Model combinedModel = ModelFactory.createDefaultModel();

        for (String ruleName : ruleNames) {
            ruleManager.getRuleModel(ruleName).ifPresent(combinedModel::add);
        }

        return combinedModel;
    }
}