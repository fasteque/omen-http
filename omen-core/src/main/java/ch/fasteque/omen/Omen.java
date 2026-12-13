package ch.fasteque.omen;

import ch.fasteque.omen.internal.dedup.SeenKeys;
import ch.fasteque.omen.internal.eval.EvalContext;
import ch.fasteque.omen.internal.eval.Match;
import ch.fasteque.omen.internal.log.LogSink;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Watches HTTP response headers and reacts to them with rules. Build an instance once, share it, and call
 * {@link #evaluate(ResponseInfo)} for every response; HTTP-client adapters do this for you.
 *
 * <pre>{@code
 * Omen omen = Omen.builder()
 *     .preset(Presets.deprecation())
 *     .preset(Presets.rateLimit().below(10))
 *     .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).once())
 *     .listener(notice -> { ... })
 *     .build();
 * }</pre>
 *
 * <p>Outside strict mode Omen is read-only: {@code evaluate} never throws, never changes its input, and contains
 * failures of rules and listeners by logging them. Malformed header values never throw in any mode. An instance is
 * immutable in configuration and safe for concurrent use; its {@code once} memory lives as long as the instance.
 *
 * <p>Records go to the platform logger ({@link System.Logger}) named {@code ch.fasteque.omen}, which bridges to SLF4J
 * or Log4j when they are present.
 */
public final class Omen {

    /** Default bound of the {@code once} memory. */
    public static final int DEFAULT_MAX_DEDUP_KEYS = 10_000;

    private static final int MAX_LOGGED_VALUE = 200;

    private final List<Rule> rules;
    private final List<NoticeListener> listeners;
    private final List<MatchListener> matchListeners;
    private final Clock clock;
    private final EndpointKeyFunction keyFunction;
    private final boolean logging;
    private final boolean strict;
    private final Level strictMinimum;
    private final LogSink log;
    private final SeenKeys seen;
    private final SeenKeys diagnostics;

    private Omen(Builder b, List<Rule> rules) {
        this.rules = rules;
        this.listeners = List.copyOf(b.listeners);
        this.matchListeners = List.copyOf(b.matchListeners);
        this.clock = b.clock;
        this.keyFunction = b.keyFunction;
        this.logging = b.logging;
        this.strict = b.strict;
        this.strictMinimum = b.strictMinimum;
        this.log = b.logSink;
        LogSink sink = b.logSink;
        int max = b.maxDedupKeys;
        this.seen = new SeenKeys(max, () -> sink.log(System.Logger.Level.DEBUG,
                "omen: de-duplication memory reached " + max + " keys and was cleared; notices may repeat", null));
        this.diagnostics = new SeenKeys(max, () -> { });
    }

    /**
     * Starts building an instance.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Applies every rule to a response, in registration order, and returns the notices emitted. Every match is first
     * delivered to the match listeners. Each emitted notice is then logged (unless logging is off) and delivered to the
     * instance listeners, then to the rule's own listeners. Repeats of {@code once} branches are suppressed from the
     * logs, the notice listeners and the result; match listeners still receive them.
     *
     * @param response the response
     * @return the emitted notices, in rule order; empty if nothing matched
     * @throws OmenStrictModeException in strict mode only, if any notice is at or above the strict minimum level
     * @throws NullPointerException    if {@code response} is {@code null}
     */
    public List<Notice> evaluate(ResponseInfo response) {
        Objects.requireNonNull(response, "response");
        Instant now = clock.instant();
        String key = endpointKey(response);
        List<Notice> emitted = new ArrayList<>();
        List<Notice> failing = new ArrayList<>();
        for (Rule rule : rules) {
            try {
                Optional<Match> match = rule.evaluator().evaluate(new EvalContext(response, now,
                        (header, value) -> reportMalformed(rule, header, value, key)));
                if (match.isEmpty()) {
                    continue;
                }
                Match m = match.get();
                Notice notice = new Notice(rule.id(), m.level(), m.header(), m.values(), response.method(),
                        response.uri(), response.status(), key, now, m.message(), m.attributes());
                notifyMatchListeners(rule, notice);
                boolean fails = strict && m.level().isAtLeast(strictMinimum);
                if (!fails && m.once() && !seen.firstTime(rule.id() + '|' + m.level() + '|' + key)) {
                    continue;
                }
                if (logging && !fails) {
                    log.log(m.level().toLoggerLevel(), format(notice), null);
                }
                emitted.add(notice);
                notifyListeners(rule, notice);
                if (fails) {
                    failing.add(notice);
                }
            } catch (RuntimeException e) {
                if (diagnostics.firstTime("rule-failure|" + rule.id())) {
                    log.log(System.Logger.Level.WARNING,
                            "omen: rule " + rule.id() + " failed unexpectedly and was skipped", e);
                }
            }
        }
        if (!failing.isEmpty()) {
            throw new OmenStrictModeException(failing);
        }
        return List.copyOf(emitted);
    }

    private String endpointKey(ResponseInfo response) {
        try {
            return Objects.requireNonNull(keyFunction.key(response.method(), response.uri()), "endpoint key");
        } catch (RuntimeException e) {
            if (diagnostics.firstTime("key-failure")) {
                log.log(System.Logger.Level.WARNING,
                        "omen: endpoint key function failed; using the default key function", e);
            }
            return EndpointKeyFunction.defaultFunction().key(response.method(), response.uri());
        }
    }

    private void notifyMatchListeners(Rule rule, Notice notice) {
        for (MatchListener listener : matchListeners) {
            try {
                listener.onMatch(notice);
            } catch (RuntimeException e) {
                if (diagnostics.firstTime("match-listener-failure|" + System.identityHashCode(listener) + '|'
                        + rule.id())) {
                    log.log(System.Logger.Level.WARNING,
                            "omen: match listener " + listener + " failed on a match of rule " + rule.id(), e);
                }
            }
        }
    }

    private void notifyListeners(Rule rule, Notice notice) {
        for (NoticeListener listener : listeners) {
            notifyListener(listener, rule, notice);
        }
        for (NoticeListener listener : rule.listeners()) {
            notifyListener(listener, rule, notice);
        }
    }

    private void notifyListener(NoticeListener listener, Rule rule, Notice notice) {
        try {
            listener.onNotice(notice);
        } catch (RuntimeException e) {
            if (diagnostics.firstTime("listener-failure|" + System.identityHashCode(listener) + '|' + rule.id())) {
                log.log(System.Logger.Level.WARNING,
                        "omen: listener " + listener + " failed on a notice of rule " + rule.id(), e);
            }
        }
    }

    private void reportMalformed(Rule rule, String header, String value, String key) {
        if (diagnostics.firstTime("malformed|" + rule.id() + '|' + header.toLowerCase(Locale.ROOT) + '|' + key)) {
            String shown = value.length() > MAX_LOGGED_VALUE ? value.substring(0, MAX_LOGGED_VALUE) + "..." : value;
            log.log(System.Logger.Level.DEBUG, "omen[" + rule.id() + "]: ignoring malformed " + header + " value \""
                    + shown + "\" on " + key, null);
        }
    }

    private static String format(Notice notice) {
        return "omen[" + notice.ruleId() + "] " + notice.message() + " on " + notice.key() + " (status "
                + notice.status() + ")";
    }

    /**
     * Configures an {@link Omen} instance. Not thread-safe; {@link #build()} takes a snapshot.
     */
    public static final class Builder {
        private final List<RuleSource> sources = new ArrayList<>();
        private final List<NoticeListener> listeners = new ArrayList<>();
        private final List<MatchListener> matchListeners = new ArrayList<>();
        private Clock clock = Clock.systemUTC();
        private EndpointKeyFunction keyFunction = EndpointKeyFunction.defaultFunction();
        private int maxDedupKeys = DEFAULT_MAX_DEDUP_KEYS;
        private boolean logging = true;
        private boolean strict;
        private Level strictMinimum = Level.WARN;
        private LogSink logSink = LogSink.platform();

        private Builder() {
        }

        /**
         * Adds a rule; rules are evaluated in the order added.
         *
         * @param rule a rule, rule builder or preset
         * @return this builder
         */
        public Builder rule(RuleSource rule) {
            sources.add(Objects.requireNonNull(rule, "rule"));
            return this;
        }

        /**
         * Adds a preset; the same as {@link #rule(RuleSource)}.
         *
         * @param preset a preset, see {@link ch.fasteque.omen.preset.Presets}
         * @return this builder
         */
        public Builder preset(RuleSource preset) {
            return rule(preset);
        }

        /**
         * Adds a listener that receives every emitted notice, before rule listeners.
         *
         * @param listener the listener
         * @return this builder
         */
        public Builder listener(NoticeListener listener) {
            listeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * Adds a match listener that receives every rule match, including repeats that {@code once} suppresses, before
         * the {@code once} check, logging and notice listeners. Use it for counting, for example metrics.
         *
         * @param listener the match listener
         * @return this builder
         */
        public Builder matchListener(MatchListener listener) {
            matchListeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * Sets the clock used by date conditions and notice timestamps; defaults to the system UTC clock.
         *
         * @param clock the clock
         * @return this builder
         */
        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /**
         * Replaces the endpoint key function; defaults to {@link EndpointKeyFunction#defaultFunction()}.
         *
         * @param keyFunction the key function
         * @return this builder
         */
        public Builder keyFunction(EndpointKeyFunction keyFunction) {
            this.keyFunction = Objects.requireNonNull(keyFunction, "keyFunction");
            return this;
        }

        /**
         * Sets the bound of the {@code once} memory; defaults to {@value Omen#DEFAULT_MAX_DEDUP_KEYS}. When full, it is
         * cleared and notices may repeat.
         *
         * @param maxDedupKeys the bound, positive; checked by {@link #build()}
         * @return this builder
         */
        public Builder maxDedupKeys(int maxDedupKeys) {
            this.maxDedupKeys = maxDedupKeys;
            return this;
        }

        /**
         * Turns logging of notices on (the default) or off. With logging off, notices only go to listeners and the
         * return value of {@link Omen#evaluate(ResponseInfo)}; diagnostics are still logged.
         *
         * @param enabled whether to log notices
         * @return this builder
         */
        public Builder logging(boolean enabled) {
            this.logging = enabled;
            return this;
        }

        /**
         * Turns on strict mode with the default minimum level {@link Level#WARN}.
         *
         * @return this builder
         * @see #strict(Level)
         */
        public Builder strict() {
            return strict(Level.WARN);
        }

        /**
         * Turns on strict mode: {@link Omen#evaluate(ResponseInfo)} throws {@link OmenStrictModeException} when a
         * response produces notices at or above {@code minimum}. Those notices are delivered to listeners but not
         * logged, and {@code once} does not apply to them, so every matching response fails. Meant for tests and CI.
         *
         * @param minimum the lowest level that fails
         * @return this builder
         */
        public Builder strict(Level minimum) {
            this.strictMinimum = Objects.requireNonNull(minimum, "minimum");
            this.strict = true;
            return this;
        }

        /** Test hook: replaces where log records go. */
        Builder logSink(LogSink logSink) {
            this.logSink = Objects.requireNonNull(logSink, "logSink");
            return this;
        }

        /**
         * Builds the instance.
         *
         * @return a new, immutable instance
         * @throws IllegalArgumentException if the dedup bound is not positive
         * @throws IllegalStateException    if two rules have the same identifier, or a rule has no branch
         */
        public Omen build() {
            if (maxDedupKeys <= 0) {
                throw new IllegalArgumentException("maxDedupKeys must be positive: " + maxDedupKeys);
            }
            List<Rule> rules = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (RuleSource source : sources) {
                Rule rule = Objects.requireNonNull(source.toRule(), "rule");
                if (!ids.add(rule.id())) {
                    throw new IllegalStateException("Duplicate rule id: " + rule.id());
                }
                rules.add(rule);
            }
            return new Omen(this, List.copyOf(rules));
        }
    }
}
