package com.dia.utility;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TemporalValuesBranchTest {

    @Test
    void toDateTimeStampUsesPragueOffsetAndTruncatesToSeconds() {
        assertThat(TemporalValues.toDateTimeStamp(Instant.parse("2025-06-27T12:23:30.987Z")))
                .isEqualTo("2025-06-27T14:23:30+02:00");
        assertThat(TemporalValues.toDateTimeStamp(Instant.parse("2025-01-10T08:00:00Z")))
                .isEqualTo("2025-01-10T09:00:00+01:00");
    }

    @Test
    void parseEaTimestampReadsCzechLocalTime() {
        assertThat(TemporalValues.parseEaTimestamp(" 2025-06-27 14:23:30 "))
                .contains(Instant.parse("2025-06-27T12:23:30Z"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "27.06.2025 14:23", "2025-06-27T14:23:30"})
    void parseEaTimestampReturnsEmptyForMissingOrUnparseable(String value) {
        assertThat(TemporalValues.parseEaTimestamp(value)).isEmpty();
    }
}
