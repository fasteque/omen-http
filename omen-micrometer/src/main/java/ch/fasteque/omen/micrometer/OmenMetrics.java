package ch.fasteque.omen.micrometer;

import ch.fasteque.omen.MatchListener;
import ch.fasteque.omen.Notice;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Counts every Omen rule match in a Micrometer registry, as the counter {@value #METRIC_NAME}.
 *
 * <p>Register it with {@link ch.fasteque.omen.Omen.Builder#matchListener(MatchListener)}. The counter is incremented
 * once per matching rule and response, including the repeats that a {@code once} branch keeps out of the logs, so it
 * shows how often an application still calls a deprecated or rate-limited API.
 *
 * <p>Tags: {@code rule} (rule id), {@code level} (lower case) and {@code host} (request host in lower case, or
 * {@code none}). The {@code endpoint} tag, the normalized endpoint key such as
 * {@code GET api.example.com/v1/users/{id}}, is off by default because it multiplies the number of series; enable it
 * with {@link Builder#endpointTag(boolean)}. With a custom endpoint key function that does not normalize paths, it
 * creates one series per URL.
 *
 * <p>Instances are immutable and thread-safe. A failure while recording is contained by Omen like any listener
 * failure: it never reaches the HTTP call.
 */
public final class OmenMetrics implements MatchListener {

    /** Name of the counter. */
    public static final String METRIC_NAME = "omen.matches";

    private static final String DESCRIPTION =
            "Omen rule matches, including repeats that once keeps out of the logs";

    private final MeterRegistry registry;
    private final boolean endpointTag;
    private final ConcurrentMap<SeriesKey, Counter> counters = new ConcurrentHashMap<>();

    /**
     * Counts matches in {@code registry} with the default tags (no endpoint tag).
     *
     * @param registry the registry
     */
    public OmenMetrics(MeterRegistry registry) {
        this(builder(registry));
    }

    private OmenMetrics(Builder builder) {
        this.registry = builder.registry;
        this.endpointTag = builder.endpointTag;
    }

    /**
     * Starts configuring an instance.
     *
     * @param registry the registry the counter is recorded in
     * @return a new builder
     */
    public static Builder builder(MeterRegistry registry) {
        return new Builder(registry);
    }

    /**
     * Increments {@value #METRIC_NAME} for the notice's rule, level, host and, if enabled, endpoint.
     *
     * @param notice the notice of the match
     */
    @Override
    public void onMatch(Notice notice) {
        SeriesKey key = new SeriesKey(notice.ruleId(), notice.level().name().toLowerCase(Locale.ROOT),
                host(notice.uri()), endpointTag ? notice.key() : null);
        counters.computeIfAbsent(key, this::register).increment();
    }

    private Counter register(SeriesKey key) {
        Counter.Builder counter = Counter.builder(METRIC_NAME)
                .description(DESCRIPTION)
                .tag("rule", key.rule())
                .tag("level", key.level())
                .tag("host", key.host());
        if (key.endpoint() != null) {
            counter.tag("endpoint", key.endpoint());
        }
        return counter.register(registry);
    }

    private static String host(URI uri) {
        String host = uri.getHost();
        return host == null ? "none" : host.toLowerCase(Locale.ROOT);
    }

    private record SeriesKey(String rule, String level, String host, String endpoint) {
    }

    /** Configures an {@link OmenMetrics}. Not thread-safe. */
    public static final class Builder {
        private final MeterRegistry registry;
        private boolean endpointTag;

        private Builder(MeterRegistry registry) {
            this.registry = Objects.requireNonNull(registry, "registry");
        }

        /**
         * Adds the {@code endpoint} tag, the normalized endpoint key of each match; off by default. Each distinct
         * endpoint becomes its own series, so enable it only when the number of endpoints is bounded.
         *
         * @param enabled whether to add the endpoint tag
         * @return this builder
         */
        public Builder endpointTag(boolean enabled) {
            this.endpointTag = enabled;
            return this;
        }

        /**
         * Builds the listener.
         *
         * @return a new, immutable instance
         */
        public OmenMetrics build() {
            return new OmenMetrics(this);
        }
    }
}
