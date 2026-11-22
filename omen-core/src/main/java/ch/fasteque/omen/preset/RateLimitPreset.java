package ch.fasteque.omen.preset;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.RuleSource;
import ch.fasteque.omen.internal.eval.EvalContext;
import ch.fasteque.omen.internal.eval.Match;
import ch.fasteque.omen.internal.eval.RuleEvaluator;
import ch.fasteque.omen.internal.eval.RuleFactory;
import ch.fasteque.omen.internal.eval.Values;
import ch.fasteque.omen.internal.parse.StructuredFields;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Rule that warns when the remaining request quota drops below a threshold. It reads:
 * <ul>
 *   <li>{@code RateLimit} (current IETF draft): a structured-field list such as
 *       {@code "burst";r=40;t=1, "daily";r=5;t=3600}, where {@code r} is the remaining quota and {@code t} the
 *       seconds until reset;</li>
 *   <li>{@code RateLimit-Remaining} (earlier IETF drafts) and {@code X-RateLimit-Remaining}: an integer.</li>
 * </ul>
 * The lowest remaining value across all of them is used. {@code RateLimit-Policy} is not read in this version, so
 * thresholds are absolute.
 *
 * <p>Default: a {@link Level#WARN} notice on <em>every</em> response whose remaining quota is strictly below 10. This
 * is the one rule that fires {@code always} by default, because a quota recovers and runs low again; call
 * {@link #once()} to fire once per endpoint instead. Notice attributes: {@code remaining}, {@code source} (the header
 * the lowest value came from), and for {@code RateLimit} also {@code reset} and {@code policy}. Values that cannot be
 * parsed are ignored. The rule identifier defaults to {@code rate-limit}. Instances are mutable builders; every
 * {@link #toRule()} takes a snapshot.
 */
public final class RateLimitPreset implements RuleSource {

    /** Default threshold: a notice is emitted when fewer requests than this remain. */
    public static final long DEFAULT_THRESHOLD = 10;

    private static final String RATE_LIMIT = "RateLimit";
    private static final String RATE_LIMIT_REMAINING = "RateLimit-Remaining";
    private static final String X_RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";

    private String id = "rate-limit";
    private long threshold = DEFAULT_THRESHOLD;
    private Level level = Level.WARN;
    private boolean once;

    RateLimitPreset() {
    }

    /**
     * Sets the threshold: a notice is emitted when the remaining quota is strictly below {@code threshold}.
     *
     * @param threshold the exclusive threshold; defaults to 10
     * @return this preset
     */
    public RateLimitPreset below(long threshold) {
        this.threshold = threshold;
        return this;
    }

    /**
     * Sets the notice level; defaults to {@link Level#WARN}.
     *
     * @param level the level
     * @return this preset
     */
    public RateLimitPreset level(Level level) {
        this.level = Objects.requireNonNull(level, "level");
        return this;
    }

    /**
     * Fires once per endpoint instead of on every response.
     *
     * @return this preset
     */
    public RateLimitPreset once() {
        this.once = true;
        return this;
    }

    /**
     * Fires on every response whose quota is below the threshold (the default).
     *
     * @return this preset
     */
    public RateLimitPreset always() {
        this.once = false;
        return this;
    }

    /**
     * Sets the rule identifier.
     *
     * @param id the identifier, not blank
     * @return this preset
     */
    public RateLimitPreset id(String id) {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("rule id must not be blank");
        }
        this.id = id;
        return this;
    }

    @Override
    public Rule toRule() {
        return RuleFactory.instance().create(id, new Evaluator(threshold, level, once), List.of());
    }

    private static final class Evaluator implements RuleEvaluator {
        private final long threshold;
        private final Level level;
        private final boolean once;

        Evaluator(long threshold, Level level, boolean once) {
            this.threshold = threshold;
            this.level = level;
            this.once = once;
        }

        @Override
        public Optional<Match> evaluate(EvalContext ctx) {
            Lowest lowest = new Lowest();

            List<String> rateLimit = ctx.values(RATE_LIMIT);
            if (!rateLimit.isEmpty()) {
                String joined = String.join(", ", rateLimit);
                Optional<List<StructuredFields.Item>> items = StructuredFields.parseList(joined);
                if (items.isEmpty()) {
                    ctx.reportMalformed(RATE_LIMIT, joined);
                } else {
                    for (StructuredFields.Item item : items.get()) {
                        Optional<Long> remaining = item.integerParameter("r");
                        if (remaining.isEmpty()) {
                            ctx.reportMalformed(RATE_LIMIT, joined);
                            continue;
                        }
                        lowest.offer(remaining.get(), RATE_LIMIT, item.textValue().orElse(null),
                                item.integerParameter("t").orElse(null));
                    }
                }
            }
            for (String header : List.of(RATE_LIMIT_REMAINING, X_RATE_LIMIT_REMAINING)) {
                for (String value : ctx.values(header)) {
                    OptionalLong remaining = Values.integer(value);
                    if (remaining.isPresent()) {
                        lowest.offer(remaining.getAsLong(), header, null, null);
                    } else {
                        ctx.reportMalformed(header, value);
                    }
                }
            }

            if (lowest.source == null || lowest.remaining >= threshold) {
                return Optional.empty();
            }
            Map<String, String> attributes = new LinkedHashMap<>();
            attributes.put("remaining", Long.toString(lowest.remaining));
            attributes.put("source", lowest.source);
            StringBuilder message = new StringBuilder("Rate limit nearly exhausted: ")
                    .append(lowest.remaining).append(" request(s) remaining (threshold ").append(threshold).append(')');
            if (lowest.reset != null) {
                attributes.put("reset", Long.toString(lowest.reset));
            }
            if (lowest.policy != null) {
                attributes.put("policy", lowest.policy);
                message.append(", policy ").append(lowest.policy);
            }
            if (lowest.reset != null) {
                message.append(", resets in ").append(lowest.reset).append(" s");
            }
            return Optional.of(new Match(level, once, lowest.source, ctx.values(lowest.source), message.toString(),
                    attributes));
        }
    }

    /** Running minimum; on ties the first source offered (RateLimit, then older headers) wins. */
    private static final class Lowest {
        long remaining;
        String source;
        String policy;
        Long reset;

        void offer(long value, String header, String policyName, Long resetSeconds) {
            if (source == null || value < remaining) {
                remaining = value;
                source = header;
                policy = policyName;
                reset = resetSeconds;
            }
        }
    }
}
