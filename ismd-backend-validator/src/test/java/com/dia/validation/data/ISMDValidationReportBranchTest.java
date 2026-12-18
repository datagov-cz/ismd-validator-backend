package com.dia.validation.data;

import com.dia.validation.GlobalValidationStatus;
import com.dia.validation.GlobalValidationSummary;
import com.dia.validation.ValidationResult;
import com.dia.validation.ValidationSeverity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ISMDValidationReportBranchTest {

    private static final Instant TS = Instant.parse("2026-01-01T00:00:00Z");

    private static final ValidationResult ERR_A =
            new ValidationResult(ValidationSeverity.ERROR, "e1", "rule-a", "https://x/a", null, null);
    private static final ValidationResult ERR_B =
            new ValidationResult(ValidationSeverity.ERROR, "e2", "rule-b", "https://x/b", null, null);
    private static final ValidationResult WARN_A =
            new ValidationResult(ValidationSeverity.WARNING, "w1", "rule-a", "https://x/a", null, null);
    private static final ValidationResult INFO_NO_FOCUS =
            new ValidationResult(ValidationSeverity.INFO, "i1", "rule-c", null, null, null);

    private final ISMDValidationReport mixed =
            new ISMDValidationReport(List.of(ERR_A, ERR_B, WARN_A, INFO_NO_FOCUS), TS);

    @Test
    void severityFiltersAndCounts() {
        assertThat(mixed.getErrors()).containsExactly(ERR_A, ERR_B);
        assertThat(mixed.getWarnings()).containsExactly(WARN_A);
        assertThat(mixed.getInfoResults()).containsExactly(INFO_NO_FOCUS);
        assertThat(mixed.getResultsBySeverity(ValidationSeverity.WARNING)).containsExactly(WARN_A);
        assertThat(mixed.getErrorCount()).isEqualTo(2);
        assertThat(mixed.getWarningCount()).isEqualTo(1);
        assertThat(mixed.getInfoCount()).isEqualTo(1);
        assertThat(mixed.hasErrors()).isTrue();
        assertThat(mixed.hasWarnings()).isTrue();
        assertThat(mixed.getTotalResultCount()).isEqualTo(4);
    }

    @Test
    void infoOnlyReport_hasNoErrorsOrWarnings() {
        ISMDValidationReport infoOnly = new ISMDValidationReport(List.of(INFO_NO_FOCUS), TS);

        assertThat(infoOnly.hasErrors()).isFalse();
        assertThat(infoOnly.hasWarnings()).isFalse();
        assertThat(infoOnly.getErrors()).isEmpty();
        assertThat(infoOnly.getWarnings()).isEmpty();
        assertThat(infoOnly.getSummary())
                .isEqualTo("Validation completed with 0 errors, 0 warnings, 1 info messages");
    }

    @Test
    void summary_emptyVsNonEmpty() {
        assertThat(ISMDValidationReport.empty().getSummary()).isEqualTo("No validation issues found");
        assertThat(mixed.getSummary())
                .isEqualTo("Validation completed with 2 errors, 1 warnings, 1 info messages");
    }

    @Test
    void groupingByRuleAndFocusNode_skipsResultsWithoutFocusNode() {
        assertThat(mixed.getResultsByRule())
                .containsOnlyKeys("rule-a", "rule-b", "rule-c");
        assertThat(mixed.getResultsByRule().get("rule-a")).containsExactly(ERR_A, WARN_A);

        assertThat(mixed.getResultsByFocusNode())
                .containsOnlyKeys("https://x/a", "https://x/b");
        assertThat(mixed.getResultsByFocusNode().get("https://x/a")).containsExactly(ERR_A, WARN_A);
    }

    @Test
    void lookupsByRuleAndFocusNode() {
        assertThat(mixed.getResultsForRule("rule-a")).containsExactly(ERR_A, WARN_A);
        assertThat(mixed.getResultsForRule("missing")).isEmpty();
        assertThat(mixed.getResultsForFocusNode("https://x/b")).containsExactly(ERR_B);
        // a result without a focus node never matches
        assertThat(mixed.getResultsForFocusNode("https://x/none")).isEmpty();
    }

    @Test
    void errorFactory_buildsSingleSystemError() {
        ISMDValidationReport report = ISMDValidationReport.error("boom");

        assertThat(report.results()).singleElement().satisfies(r -> {
            assertThat(r.severity()).isEqualTo(ValidationSeverity.ERROR);
            assertThat(r.message()).isEqualTo("boom");
            assertThat(r.ruleName()).isEqualTo("system-error");
            assertThat(r.focusNodeUri()).isNull();
        });
        assertThat(report.global()).isNull();
    }

    @Test
    void withGlobal_keepsResultsAndTimestamp() {
        ISMDValidationReport withGlobal = mixed.withGlobal(GlobalValidationSummary.unavailable());

        assertThat(withGlobal.results()).isEqualTo(mixed.results());
        assertThat(withGlobal.timestamp()).isEqualTo(TS);
        assertThat(withGlobal.global().status()).isEqualTo(GlobalValidationStatus.UNAVAILABLE);
    }

    @Test
    void toString_reportsCounts() {
        assertThat(mixed.toString())
                .isEqualTo("ValidationReport{results=4, errors=2, warnings=1, information=1, timestamp=" + TS + "}");
    }

    @Test
    void resultSeverityPredicates() {
        assertThat(INFO_NO_FOCUS.isInfo()).isTrue();
        assertThat(ERR_A.isInfo()).isFalse();
        assertThat(ERR_A.isError()).isTrue();
        assertThat(WARN_A.isWarning()).isTrue();
    }
}
