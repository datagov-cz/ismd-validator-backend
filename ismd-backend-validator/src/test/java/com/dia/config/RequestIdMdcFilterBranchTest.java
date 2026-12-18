package com.dia.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.dia.constants.FormatConstants.Converter.LOG_REQUEST_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link RequestIdMdcFilter}: a well-formed inbound {@code X-Request-Id} is reused, anything else is replaced by a
 * fresh UUID; the id is visible in the MDC while the chain runs, echoed on the response, and removed afterwards.
 */
class RequestIdMdcFilterBranchTest {

    private final RequestIdMdcFilter filter = new RequestIdMdcFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    /** Runs the filter and returns the request id the chain saw in the MDC. */
    private String run(MockHttpServletRequest request, MockHttpServletResponse response) throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        FilterChain chain = (req, res) -> seen.set(MDC.get(LOG_REQUEST_ID));
        filter.doFilter(request, response, chain);
        return seen.get();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc-DEF_123", "tool-7f3a", "Z", "0123456789"})
    void wellFormedInboundId_isReusedInMdcAndEchoed(String inbound) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, inbound);
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = run(request, response);

        assertThat(seen).isEqualTo(inbound);
        assertThat(response.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo(inbound);
        assertThat(MDC.get(LOG_REQUEST_ID)).as("removed after the request").isNull();
    }

    @Test
    void inboundIdIsTrimmed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, "  req-42  ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(run(request, response)).isEqualTo("req-42");
        assertThat(response.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo("req-42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "has space", "semi;colon", "new\nline", "dot.ted", "slash/x", "ž-czech",
            "{curly}", "at@sign", "col:on", "a`b", "[x]", "~tilde"})
    void malformedInboundId_isReplacedByUuid(String inbound) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, inbound);
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = run(request, response);

        assertThat(seen).isNotEqualTo(inbound.trim());
        assertThat(UUID.fromString(seen).toString()).isEqualTo(seen);
        assertThat(response.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo(seen);
    }

    @Test
    void tooLongInboundId_isReplacedByUuid_butMaxLengthIsKept() throws Exception {
        String max = "a".repeat(128);
        MockHttpServletRequest atLimit = new MockHttpServletRequest();
        atLimit.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, max);
        assertThat(run(atLimit, new MockHttpServletResponse())).isEqualTo(max);

        MockHttpServletRequest overLimit = new MockHttpServletRequest();
        overLimit.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, max + "a");
        String seen = run(overLimit, new MockHttpServletResponse());
        assertThat(UUID.fromString(seen).toString()).isEqualTo(seen);
    }

    @Test
    void missingInboundId_generatesUuid_uniquePerRequest() throws Exception {
        MockHttpServletResponse first = new MockHttpServletResponse();
        MockHttpServletResponse second = new MockHttpServletResponse();

        String a = run(new MockHttpServletRequest(), first);
        String b = run(new MockHttpServletRequest(), second);

        assertThat(UUID.fromString(a).toString()).isEqualTo(a);
        assertThat(a).isNotEqualTo(b);
        assertThat(first.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo(a);
        assertThat(second.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo(b);
    }

    @Test
    void mdcIsClearedEvenWhenTheChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestIdMdcFilter.REQUEST_ID_HEADER, "boom-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain failing = (req, res) -> {
            assertThat(MDC.get(LOG_REQUEST_ID)).isEqualTo("boom-1");
            throw new IllegalStateException("downstream failure");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failing))
                .isInstanceOf(IllegalStateException.class);
        assertThat(MDC.get(LOG_REQUEST_ID)).isNull();
        assertThat(response.getHeader(RequestIdMdcFilter.REQUEST_ID_HEADER)).isEqualTo("boom-1");
    }
}
