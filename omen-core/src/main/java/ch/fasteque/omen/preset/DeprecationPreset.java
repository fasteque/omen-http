package ch.fasteque.omen.preset;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.RuleSource;
import ch.fasteque.omen.internal.eval.EvalContext;
import ch.fasteque.omen.internal.eval.Match;
import ch.fasteque.omen.internal.eval.RuleEvaluator;
import ch.fasteque.omen.internal.eval.RuleFactory;
import ch.fasteque.omen.internal.eval.Values;
import ch.fasteque.omen.internal.parse.HttpDates;
import ch.fasteque.omen.internal.parse.LinkHeader;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Rule for API end of life, built from three headers:
 * <ul>
 *   <li>{@code Deprecation} (RFC 9745): a structured-field date such as {@code @1688169599}, an HTTP-date (common in
 *       practice), or the legacy token {@code true}, meaning deprecated with no date;</li>
 *   <li>{@code Sunset} (RFC 8594): an HTTP-date after which the resource may stop responding;</li>
 *   <li>{@code Link}: targets with relation {@code deprecation}, {@code sunset} or {@code successor-version} are added
 *       to the notice; {@code Link} alone never triggers a notice.</li>
 * </ul>
 *
 * <p>At most one notice per response, the first that applies:
 * <ol>
 *   <li>{@link Level#ERROR}, once, when the sunset is within the sunset window (default 30 days) or has passed;</li>
 *   <li>{@link Level#WARN}, once, when the resource is deprecated now;</li>
 *   <li>{@link Level#INFO}, once, when the deprecation date is in the future;</li>
 *   <li>{@link Level#INFO}, once, when only a sunset beyond the window is announced.</li>
 * </ol>
 *
 * <p>Notice attributes, when known: {@code deprecation} (ISO-8601 instant or {@code true}), {@code sunset} (ISO-8601
 * instant), {@code link.deprecation}, {@code link.sunset} and {@code link.successor-version}. Values that cannot be
 * parsed are ignored. The rule identifier defaults to {@code deprecation}. Instances are mutable builders; every
 * {@link #toRule()} takes a snapshot.
 */
public final class DeprecationPreset implements RuleSource {

    /** Default sunset window: an ERROR is raised this long before the sunset. */
    public static final Duration DEFAULT_SUNSET_WINDOW = Duration.ofDays(30);

    private static final String DEPRECATION = "Deprecation";
    private static final String SUNSET = "Sunset";
    private static final List<String> LINK_RELS = List.of("deprecation", "sunset", "successor-version");

    private String id = "deprecation";
    private Duration sunsetWindow = DEFAULT_SUNSET_WINDOW;
    private boolean sunsetOnce = true;

    DeprecationPreset() {
    }

    /**
     * Sets the rule identifier.
     *
     * @param id the identifier, not blank
     * @return this preset
     */
    public DeprecationPreset id(String id) {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("rule id must not be blank");
        }
        this.id = id;
        return this;
    }

    /**
     * Sets how long before the sunset the ERROR notice starts; defaults to 30 days.
     *
     * @param window the window, not negative
     * @return this preset
     */
    public DeprecationPreset sunsetWithin(Duration window) {
        Objects.requireNonNull(window, "window");
        if (window.isNegative()) {
            throw new IllegalArgumentException("window must not be negative: " + window);
        }
        this.sunsetWindow = window;
        return this;
    }

    /**
     * Makes the ERROR notice (sunset within the window or passed) fire on every response instead of once per
     * endpoint.
     *
     * @return this preset
     */
    public DeprecationPreset sunsetAlways() {
        this.sunsetOnce = false;
        return this;
    }

    @Override
    public Rule toRule() {
        return RuleFactory.instance().create(id, new Evaluator(sunsetWindow, sunsetOnce), List.of());
    }

    private static final class Evaluator implements RuleEvaluator {
        private final Duration window;
        private final boolean sunsetOnce;

        Evaluator(Duration window, boolean sunsetOnce) {
            this.window = window;
            this.sunsetOnce = sunsetOnce;
        }

        @Override
        public Optional<Match> evaluate(EvalContext ctx) {
            Instant now = ctx.now();
            List<String> deprecationValues = ctx.values(DEPRECATION);
            List<String> sunsetValues = ctx.values(SUNSET);
            Deprecated deprecation = parseDeprecation(deprecationValues, ctx);
            Instant sunset = parseSunset(sunsetValues, ctx);
            if (deprecation == null && sunset == null) {
                return Optional.empty();
            }

            Map<String, String> attributes = new LinkedHashMap<>();
            if (deprecation != null) {
                attributes.put("deprecation", deprecation.date == null ? "true" : deprecation.date.toString());
            }
            if (sunset != null) {
                attributes.put("sunset", sunset.toString());
            }
            List<LinkHeader.Link> links = LinkHeader.parse(ctx.values("Link"), ctx.response().uri());
            for (String rel : LINK_RELS) {
                URI target = LinkHeader.firstTarget(links, rel);
                if (target != null) {
                    attributes.put("link." + rel, target.toString());
                }
            }

            Level level;
            boolean once = true;
            String header;
            String summary;
            if (sunset != null && !sunset.isAfter(now.plus(window))) {
                level = Level.ERROR;
                once = sunsetOnce;
                header = SUNSET;
                summary = sunset.isAfter(now) ? "API sunset in " + Duration.between(now, sunset).toDays()
                        + " day(s), at " + sunset : "API sunset passed at " + sunset;
            } else if (deprecation != null && (deprecation.date == null || !deprecation.date.isAfter(now))) {
                level = Level.WARN;
                header = DEPRECATION;
                summary = deprecation.date == null ? "API deprecated" : "API deprecated since " + deprecation.date;
            } else if (deprecation != null) {
                level = Level.INFO;
                header = DEPRECATION;
                summary = "API will be deprecated at " + deprecation.date;
            } else {
                level = Level.INFO;
                header = SUNSET;
                summary = "API sunset announced for " + sunset;
            }

            StringBuilder message = new StringBuilder(summary);
            if (sunset != null && !header.equals(SUNSET)) {
                message.append("; sunset at ").append(sunset);
            }
            String successor = attributes.get("link.successor-version");
            if (successor != null) {
                message.append("; successor: ").append(successor);
            }
            String policy = attributes.get("link.deprecation");
            if (policy != null) {
                message.append("; details: ").append(policy);
            }
            List<String> values = header.equals(SUNSET) ? sunsetValues : deprecationValues;
            return Optional.of(new Match(level, once, header, values, message.toString(), attributes));
        }

        /** Returns the first usable Deprecation value, or null. */
        private static Deprecated parseDeprecation(List<String> values, EvalContext ctx) {
            for (String value : values) {
                if (value.strip().equalsIgnoreCase("true")) {
                    return new Deprecated(null);
                }
                Optional<Instant> date = Values.date(value, ctx.now());
                if (date.isPresent()) {
                    return new Deprecated(date.get());
                }
                ctx.reportMalformed(DEPRECATION, value);
            }
            return null;
        }

        /** Returns the first usable Sunset value, or null. */
        private static Instant parseSunset(List<String> values, EvalContext ctx) {
            for (String value : values) {
                Optional<Instant> date = HttpDates.parse(value, ctx.now());
                if (date.isPresent()) {
                    return date.get();
                }
                ctx.reportMalformed(SUNSET, value);
            }
            return null;
        }
    }

    /** A parsed Deprecation header; {@code date} is null for the legacy {@code true}. */
    private record Deprecated(Instant date) {
    }
}
