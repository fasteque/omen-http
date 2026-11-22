package ch.fasteque.omen.internal.eval;

import ch.fasteque.omen.ResponseInfo;
import java.time.Instant;
import java.util.List;

/** What a {@link RuleEvaluator} gets to work with for one response. */
public final class EvalContext {

    /** Receives values a rule could not parse. */
    @FunctionalInterface
    public interface MalformedReporter {
        /**
         * Reports a malformed value.
         *
         * @param header the header name
         * @param value  the value that could not be parsed
         */
        void report(String header, String value);
    }

    private final ResponseInfo response;
    private final Instant now;
    private final MalformedReporter reporter;

    /**
     * Creates a context.
     *
     * @param response the response
     * @param now      the evaluation instant
     * @param reporter where malformed values go
     */
    public EvalContext(ResponseInfo response, Instant now, MalformedReporter reporter) {
        this.response = response;
        this.now = now;
        this.reporter = reporter;
    }

    /**
     * Returns the response.
     *
     * @return the response
     */
    public ResponseInfo response() {
        return response;
    }

    /**
     * Returns the evaluation instant.
     *
     * @return now, from the injected clock
     */
    public Instant now() {
        return now;
    }

    /**
     * Returns the values of a header.
     *
     * @param name the header name, case-insensitive
     * @return the values, empty if absent
     */
    public List<String> values(String name) {
        return response.header(name);
    }

    /**
     * Reports a value that could not be parsed; Omen logs it at DEBUG once per rule, header and endpoint.
     *
     * @param header the header name
     * @param value  the value
     */
    public void reportMalformed(String header, String value) {
        reporter.report(header, value);
    }
}
