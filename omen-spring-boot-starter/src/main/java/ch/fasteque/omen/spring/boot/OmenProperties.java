package ch.fasteque.omen.spring.boot;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.preset.DeprecationPreset;
import ch.fasteque.omen.preset.RateLimitPreset;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

/**
 * Configuration of the auto-configured {@link ch.fasteque.omen.Omen} bean, bound from the {@code omen.*} properties.
 *
 * <p>Spring Boot validates an instance through its {@link Validator} implementation after binding, so an invalid rule
 * fails application startup with a message that names the offending property.
 */
@ConfigurationProperties(prefix = "omen")
public class OmenProperties implements Validator {

    /** Whether the Omen auto-configuration is enabled: the Omen bean and its registration on the client builders. */
    private boolean enabled = true;

    /** Whether Omen logs notices through System.Logger "ch.fasteque.omen". Listeners receive notices either way. */
    private boolean logging = true;

    /** Strict mode: notices at or above a minimum level fail the call. */
    private final Strict strict = new Strict();

    /** Deprecation preset: Deprecation, Sunset and Link headers (RFC 9745, RFC 8594). */
    private final Deprecation deprecation = new Deprecation();

    /** Rate-limit preset: RateLimit, RateLimit-Remaining and X-RateLimit-Remaining headers. */
    private final RateLimit rateLimit = new RateLimit();

    /** Custom header rules, keyed by rule id. */
    private Map<String, Rule> rules = new LinkedHashMap<>();

    /** Micrometer metrics: the omen.matches counter, when Micrometer and a MeterRegistry bean are present. */
    private final Metrics metrics = new Metrics();

    /** Creates properties with every default value. */
    public OmenProperties() {
    }

    /**
     * Returns whether the auto-configuration is enabled.
     *
     * @return whether the auto-configuration is enabled
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether the auto-configuration is enabled.
     *
     * @param enabled whether the auto-configuration is enabled
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Returns whether Omen logs notices.
     *
     * @return whether Omen logs notices
     */
    public boolean isLogging() {
        return logging;
    }

    /**
     * Sets whether Omen logs notices.
     *
     * @param logging whether Omen logs notices
     */
    public void setLogging(boolean logging) {
        this.logging = logging;
    }

    /**
     * Returns the strict-mode settings.
     *
     * @return the strict-mode settings
     */
    public Strict getStrict() {
        return strict;
    }

    /**
     * Returns the deprecation preset settings.
     *
     * @return the deprecation preset settings
     */
    public Deprecation getDeprecation() {
        return deprecation;
    }

    /**
     * Returns the rate-limit preset settings.
     *
     * @return the rate-limit preset settings
     */
    public RateLimit getRateLimit() {
        return rateLimit;
    }

    /**
     * Returns the Micrometer metrics settings.
     *
     * @return the metrics settings
     */
    public Metrics getMetrics() {
        return metrics;
    }

    /**
     * Returns the custom rules, keyed by rule id, in configuration order.
     *
     * @return the custom rules
     */
    public Map<String, Rule> getRules() {
        return rules;
    }

    /**
     * Sets the custom rules, keyed by rule id.
     *
     * @param rules the custom rules
     */
    public void setRules(Map<String, Rule> rules) {
        this.rules = rules;
    }

    /**
     * Supports {@code OmenProperties} only.
     *
     * @param clazz the class to check
     * @return whether {@code clazz} is {@code OmenProperties}
     */
    @Override
    public boolean supports(Class<?> clazz) {
        return OmenProperties.class.isAssignableFrom(clazz);
    }

    /**
     * Checks the preset windows and every custom rule. Each error message names the {@code omen.*} property at fault.
     *
     * @param target the bound properties
     * @param errors where errors are registered
     */
    @Override
    public void validate(Object target, Errors errors) {
        OmenProperties properties = (OmenProperties) target;
        if (properties.deprecation.sunsetWithin == null || properties.deprecation.sunsetWithin.isNegative()) {
            errors.rejectValue("deprecation.sunsetWithin", "omen.negative",
                    "omen.deprecation.sunset-within must be zero or positive");
        }
        properties.rules.forEach((id, rule) -> validateRule(properties, id, rule, errors));
    }

    private static void validateRule(OmenProperties properties, String id, Rule rule, Errors errors) {
        String path = "rules[" + id + "]";
        String name = "omen.rules." + id;
        if (rule == null) {
            errors.rejectValue(path, "omen.rule", name + " must define a header and branches");
            return;
        }
        if ((properties.deprecation.enabled && id.equals("deprecation"))
                || (properties.rateLimit.enabled && id.equals("rate-limit"))) {
            errors.rejectValue(path, "omen.rule.id", name + " has the same id as the " + id
                    + " preset; rename the rule or set omen." + id + ".enabled=false");
        }
        if (rule.header == null || rule.header.isBlank()) {
            errors.rejectValue(path + ".header", "omen.rule.header", name + ".header must name a header");
        }
        if (rule.branches.isEmpty()) {
            errors.rejectValue(path + ".branches", "omen.rule.branches", name + ".branches must contain at least one branch");
        }
        for (int i = 0; i < rule.branches.size(); i++) {
            validateBranch(rule.branches.get(i), path + ".branches[" + i + "]", name + ".branches[" + i + "]", errors);
        }
    }

    private static void validateBranch(Branch branch, String path, String name, Errors errors) {
        if (branch == null) {
            errors.rejectValue(path, "omen.branch", name + " must set one condition and a level");
            return;
        }
        List<String> conditions = branch.conditionNames();
        if (conditions.size() != 1) {
            errors.rejectValue(path, "omen.branch.condition", name + " must set exactly one condition"
                    + " (present, equals, matches, date-within, date-in-past, below), found "
                    + (conditions.isEmpty() ? "none" : String.join(", ", conditions)));
        }
        if (branch.level == null) {
            errors.rejectValue(path + ".level", "omen.branch.level", name + ".level must be set");
        }
        if (branch.matches != null) {
            try {
                Pattern.compile(branch.matches);
            } catch (PatternSyntaxException e) {
                errors.rejectValue(path + ".matches", "omen.branch.matches",
                        name + ".matches is not a valid regular expression: " + e.getDescription());
            }
        }
        if (branch.dateWithin != null && branch.dateWithin.isNegative()) {
            errors.rejectValue(path + ".dateWithin", "omen.negative", name + ".date-within must be zero or positive");
        }
    }

    /** Strict-mode settings. */
    public static class Strict {

        /** Whether strict mode is on: a notice at or above the minimum level fails the call. */
        private boolean enabled = false;

        /** Lowest notice level that fails a call in strict mode. */
        private Level minimumLevel = Level.WARN;

        /** Creates the default settings: strict mode off, minimum level WARN. */
        public Strict() {
        }

        /**
         * Returns whether strict mode is on.
         *
         * @return whether strict mode is on
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether strict mode is on.
         *
         * @param enabled whether strict mode is on
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * Returns the lowest level that fails a call.
         *
         * @return the lowest level that fails a call
         */
        public Level getMinimumLevel() {
            return minimumLevel;
        }

        /**
         * Sets the lowest level that fails a call.
         *
         * @param minimumLevel the lowest level that fails a call
         */
        public void setMinimumLevel(Level minimumLevel) {
            this.minimumLevel = minimumLevel;
        }
    }

    /** Micrometer metrics settings. */
    public static class Metrics {

        /**
         * Whether to record the omen.matches counter when Micrometer and a MeterRegistry bean are present. It counts
         * every rule match, including repeats that once keeps out of the logs.
         */
        private boolean enabled = true;

        /**
         * Whether to tag the counter with the normalized endpoint, for example "GET api.example.com/v1/users/{id}".
         * Each endpoint becomes its own series.
         */
        private boolean endpointTag = false;

        /** Creates metrics settings with every default value. */
        public Metrics() {
        }

        /**
         * Returns whether metrics are recorded.
         *
         * @return whether metrics are recorded
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether metrics are recorded.
         *
         * @param enabled whether metrics are recorded
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * Returns whether the counter carries the endpoint tag.
         *
         * @return whether the counter carries the endpoint tag
         */
        public boolean isEndpointTag() {
            return endpointTag;
        }

        /**
         * Sets whether the counter carries the endpoint tag.
         *
         * @param endpointTag whether the counter carries the endpoint tag
         */
        public void setEndpointTag(boolean endpointTag) {
            this.endpointTag = endpointTag;
        }
    }

    /** Deprecation preset settings. */
    public static class Deprecation {

        /** Whether the deprecation preset is on. */
        private boolean enabled = true;

        /** How long before the Sunset date the ERROR notice starts. */
        private Duration sunsetWithin = DeprecationPreset.DEFAULT_SUNSET_WINDOW;

        /** Whether the ERROR notice for a near or passed sunset fires once per endpoint instead of on every response. */
        private boolean sunsetOnce = true;

        /** Creates the default settings: preset on, 30-day sunset window, sunset notice once per endpoint. */
        public Deprecation() {
        }

        /**
         * Returns whether the deprecation preset is on.
         *
         * @return whether the deprecation preset is on
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether the deprecation preset is on.
         *
         * @param enabled whether the deprecation preset is on
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * Returns how long before the sunset the ERROR notice starts.
         *
         * @return the sunset window
         */
        public Duration getSunsetWithin() {
            return sunsetWithin;
        }

        /**
         * Sets how long before the sunset the ERROR notice starts.
         *
         * @param sunsetWithin the sunset window
         */
        public void setSunsetWithin(Duration sunsetWithin) {
            this.sunsetWithin = sunsetWithin;
        }

        /**
         * Returns whether the sunset ERROR notice fires once per endpoint.
         *
         * @return whether the sunset ERROR notice fires once per endpoint
         */
        public boolean isSunsetOnce() {
            return sunsetOnce;
        }

        /**
         * Sets whether the sunset ERROR notice fires once per endpoint.
         *
         * @param sunsetOnce whether the sunset ERROR notice fires once per endpoint
         */
        public void setSunsetOnce(boolean sunsetOnce) {
            this.sunsetOnce = sunsetOnce;
        }
    }

    /** Rate-limit preset settings. */
    public static class RateLimit {

        /** Whether the rate-limit preset is on. Off by default: it fires on every response below the threshold. */
        private boolean enabled = false;

        /** Threshold: a notice is emitted when the remaining quota is strictly below this value. */
        private long below = RateLimitPreset.DEFAULT_THRESHOLD;

        /** Level of the rate-limit notice. */
        private Level level = Level.WARN;

        /** Whether the notice fires once per endpoint instead of on every response below the threshold. */
        private boolean once = false;

        /** Creates the default settings: preset off, threshold 10, level WARN, on every response. */
        public RateLimit() {
        }

        /**
         * Returns whether the rate-limit preset is on.
         *
         * @return whether the rate-limit preset is on
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether the rate-limit preset is on.
         *
         * @param enabled whether the rate-limit preset is on
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * Returns the exclusive threshold.
         *
         * @return the exclusive threshold
         */
        public long getBelow() {
            return below;
        }

        /**
         * Sets the exclusive threshold.
         *
         * @param below the exclusive threshold
         */
        public void setBelow(long below) {
            this.below = below;
        }

        /**
         * Returns the notice level.
         *
         * @return the notice level
         */
        public Level getLevel() {
            return level;
        }

        /**
         * Sets the notice level.
         *
         * @param level the notice level
         */
        public void setLevel(Level level) {
            this.level = level;
        }

        /**
         * Returns whether the notice fires once per endpoint.
         *
         * @return whether the notice fires once per endpoint
         */
        public boolean isOnce() {
            return once;
        }

        /**
         * Sets whether the notice fires once per endpoint.
         *
         * @param once whether the notice fires once per endpoint
         */
        public void setOnce(boolean once) {
            this.once = once;
        }
    }

    /** A custom header rule: a header and its ordered branches, the first matching branch wins. */
    public static class Rule {

        /** Response header the rule watches, matched case-insensitively. */
        private String header;

        /** Ordered branches; the first branch whose condition holds decides the notice. */
        private List<Branch> branches = new ArrayList<>();

        /** Creates an empty rule. */
        public Rule() {
        }

        /**
         * Returns the watched header.
         *
         * @return the watched header
         */
        public String getHeader() {
            return header;
        }

        /**
         * Sets the watched header.
         *
         * @param header the watched header
         */
        public void setHeader(String header) {
            this.header = header;
        }

        /**
         * Returns the ordered branches.
         *
         * @return the ordered branches
         */
        public List<Branch> getBranches() {
            return branches;
        }

        /**
         * Sets the ordered branches.
         *
         * @param branches the ordered branches
         */
        public void setBranches(List<Branch> branches) {
            this.branches = branches;
        }
    }

    /** One branch of a custom rule: exactly one condition, a level, and once or always. */
    public static class Branch {

        /** Condition: the header is present. */
        private Boolean present;

        /** Condition: a header value equals this string. */
        private String equals;

        /** Condition: a header value, trimmed, fully matches this regular expression. */
        private String matches;

        /** Condition: the header holds a date within this duration from now. */
        private Duration dateWithin;

        /** Condition: the header holds a date in the past. */
        private Boolean dateInPast;

        /** Condition: the header holds a number strictly below this value. */
        private Long below;

        /** Level of the notice when this branch matches. */
        private Level level;

        /** Whether the notice fires once per endpoint instead of on every matching response. */
        private boolean once = true;

        /** Creates an empty branch. */
        public Branch() {
        }

        /** Names of the conditions that are set; true-valued booleans only. */
        List<String> conditionNames() {
            List<String> names = new ArrayList<>(1);
            if (Boolean.TRUE.equals(present)) {
                names.add("present");
            }
            if (equals != null) {
                names.add("equals");
            }
            if (matches != null) {
                names.add("matches");
            }
            if (dateWithin != null) {
                names.add("date-within");
            }
            if (Boolean.TRUE.equals(dateInPast)) {
                names.add("date-in-past");
            }
            if (below != null) {
                names.add("below");
            }
            return names;
        }

        /**
         * Returns whether the present condition is set.
         *
         * @return the present condition, or {@code null}
         */
        public Boolean getPresent() {
            return present;
        }

        /**
         * Sets the present condition; only {@code true} counts as set.
         *
         * @param present the present condition
         */
        public void setPresent(Boolean present) {
            this.present = present;
        }

        /**
         * Returns the expected value of the equals condition.
         *
         * @return the expected value, or {@code null}
         */
        public String getEquals() {
            return equals;
        }

        /**
         * Sets the expected value of the equals condition.
         *
         * @param equals the expected value
         */
        public void setEquals(String equals) {
            this.equals = equals;
        }

        /**
         * Returns the regular expression of the matches condition.
         *
         * @return the regular expression, or {@code null}
         */
        public String getMatches() {
            return matches;
        }

        /**
         * Sets the regular expression of the matches condition.
         *
         * @param matches the regular expression
         */
        public void setMatches(String matches) {
            this.matches = matches;
        }

        /**
         * Returns the window of the date-within condition.
         *
         * @return the window, or {@code null}
         */
        public Duration getDateWithin() {
            return dateWithin;
        }

        /**
         * Sets the window of the date-within condition.
         *
         * @param dateWithin the window
         */
        public void setDateWithin(Duration dateWithin) {
            this.dateWithin = dateWithin;
        }

        /**
         * Returns whether the date-in-past condition is set.
         *
         * @return the date-in-past condition, or {@code null}
         */
        public Boolean getDateInPast() {
            return dateInPast;
        }

        /**
         * Sets the date-in-past condition; only {@code true} counts as set.
         *
         * @param dateInPast the date-in-past condition
         */
        public void setDateInPast(Boolean dateInPast) {
            this.dateInPast = dateInPast;
        }

        /**
         * Returns the exclusive limit of the below condition.
         *
         * @return the limit, or {@code null}
         */
        public Long getBelow() {
            return below;
        }

        /**
         * Sets the exclusive limit of the below condition.
         *
         * @param below the limit
         */
        public void setBelow(Long below) {
            this.below = below;
        }

        /**
         * Returns the notice level.
         *
         * @return the notice level, or {@code null}
         */
        public Level getLevel() {
            return level;
        }

        /**
         * Sets the notice level.
         *
         * @param level the notice level
         */
        public void setLevel(Level level) {
            this.level = level;
        }

        /**
         * Returns whether the notice fires once per endpoint.
         *
         * @return whether the notice fires once per endpoint
         */
        public boolean isOnce() {
            return once;
        }

        /**
         * Sets whether the notice fires once per endpoint.
         *
         * @param once whether the notice fires once per endpoint
         */
        public void setOnce(boolean once) {
            this.once = once;
        }
    }
}
