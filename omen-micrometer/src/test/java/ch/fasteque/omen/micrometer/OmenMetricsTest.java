package ch.fasteque.omen.micrometer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.ResponseInfo;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.Presets;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** micrometer-metrics spec, run through real Omen instances. */
class OmenMetricsTest {

    private static final String DEPRECATION = "@1688169599";

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final List<LogRecord> logs = new CopyOnWriteArrayList<>();
    private final Logger omenLogger = Logger.getLogger("ch.fasteque.omen");
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord record) {
            logs.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void captureLogs() {
        omenLogger.addHandler(capture);
    }

    @AfterEach
    void releaseLogs() {
        omenLogger.removeHandler(capture);
    }

    private static ResponseInfo get(String uri, String... headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            map.computeIfAbsent(headers[i], k -> new ArrayList<>()).add(headers[i + 1]);
        }
        return new ResponseInfo("GET", URI.create(uri), 200, map);
    }

    private static Rule.Branches apiWarn() {
        return Rule.header("X-Api-Warn").id("api-warn").whenPresent().log(Level.WARN);
    }

    private List<Counter> counters() {
        return List.copyOf(registry.find(OmenMetrics.METRIC_NAME).counters());
    }

    private static Map<String, String> tags(Meter meter) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (Tag tag : meter.getId().getTags()) {
            tags.put(tag.getKey(), tag.getValue());
        }
        return tags;
    }

    @Test
    void repeatsAreCounted() {
        Omen omen = Omen.builder().rule(apiWarn()).matchListener(new OmenMetrics(registry)).build();

        for (int i = 0; i < 3; i++) {
            omen.evaluate(get("https://api.example.com/v1/users/42", "X-Api-Warn", "retiring"));
        }

        assertThat(logs).filteredOn(r -> r.getMessage().contains("api-warn")).hasSize(1);
        assertThat(registry.get(OmenMetrics.METRIC_NAME).tag("rule", "api-warn").counter().count()).isEqualTo(3.0);
    }

    @Test
    void oneIncrementPerMatchingRule() {
        Omen omen = Omen.builder().preset(Presets.deprecation()).rule(apiWarn())
                .matchListener(new OmenMetrics(registry)).build();

        omen.evaluate(get("https://api.example.com/v1/users", "Deprecation", DEPRECATION, "X-Api-Warn", "retiring"));

        assertThat(registry.get(OmenMetrics.METRIC_NAME).tag("rule", "deprecation").counter().count()).isEqualTo(1.0);
        assertThat(registry.get(OmenMetrics.METRIC_NAME).tag("rule", "api-warn").counter().count()).isEqualTo(1.0);
    }

    @Test
    void noMatchNoIncrement() {
        Omen omen = Omen.builder().preset(Presets.deprecation()).matchListener(new OmenMetrics(registry)).build();

        omen.evaluate(get("https://api.example.com/v1/users", "X-Other", "x"));

        assertThat(registry.find(OmenMetrics.METRIC_NAME).meters()).isEmpty();
    }

    @Test
    void tagsOfADeprecationMatch() {
        Omen omen = Omen.builder().preset(Presets.deprecation()).matchListener(new OmenMetrics(registry)).build();

        omen.evaluate(get("https://API.example.com/v1/users/42", "Deprecation", DEPRECATION));

        assertThat(counters()).singleElement().satisfies(c -> {
            assertThat(c.getId().getName()).isEqualTo("omen.matches");
            assertThat(tags(c)).containsExactlyInAnyOrderEntriesOf(
                    Map.of("rule", "deprecation", "level", "warn", "host", "api.example.com"));
            assertThat(c.count()).isEqualTo(1.0);
            assertThat(c.getId().getDescription()).contains("including repeats");
        });
    }

    @Test
    void pathsDoNotCreateNewSeries() {
        Omen omen = Omen.builder().rule(apiWarn()).matchListener(new OmenMetrics(registry)).build();

        for (String path : List.of("/v1/users/1", "/v1/users/2", "/v1/orders")) {
            omen.evaluate(get("https://api.example.com" + path, "X-Api-Warn", "retiring"));
        }

        assertThat(counters()).singleElement().satisfies(c -> assertThat(c.count()).isEqualTo(3.0));
    }

    @Test
    void relativeUri() {
        Omen omen = Omen.builder().rule(apiWarn()).matchListener(new OmenMetrics(registry)).build();

        omen.evaluate(get("/v1/users", "X-Api-Warn", "retiring"));

        assertThat(counters()).singleElement().satisfies(c -> assertThat(tags(c)).containsEntry("host", "none"));
    }

    @Test
    void endpointTagOn() {
        Omen omen = Omen.builder().rule(apiWarn())
                .matchListener(OmenMetrics.builder(registry).endpointTag(true).build()).build();

        omen.evaluate(get("https://api.example.com/v1/users/1", "X-Api-Warn", "retiring"));
        omen.evaluate(get("https://api.example.com/v1/users/2", "X-Api-Warn", "retiring"));

        assertThat(counters()).singleElement().satisfies(c -> {
            assertThat(tags(c)).containsEntry("endpoint", "GET api.example.com/v1/users/{id}").hasSize(4);
            assertThat(c.count()).isEqualTo(2.0);
        });
    }

    @Test
    void endpointTagOffByDefault() {
        Omen omen = Omen.builder().rule(apiWarn()).matchListener(new OmenMetrics(registry)).build();

        omen.evaluate(get("https://api.example.com/v1/users/1", "X-Api-Warn", "retiring"));

        assertThat(counters()).singleElement().satisfies(c -> assertThat(tags(c)).doesNotContainKey("endpoint"));
    }

    @Test
    void failingRegistry() {
        SimpleMeterRegistry failing = new SimpleMeterRegistry() {
            @Override
            protected Counter newCounter(Meter.Id id) {
                return new Counter() {
                    @Override
                    public void increment(double amount) {
                        throw new IllegalStateException("registry down");
                    }

                    @Override
                    public double count() {
                        return 0;
                    }

                    @Override
                    public Meter.Id getId() {
                        return id;
                    }
                };
            }
        };
        List<Notice> delivered = new CopyOnWriteArrayList<>();
        Omen omen = Omen.builder().rule(apiWarn()).matchListener(new OmenMetrics(failing))
                .listener(delivered::add).build();

        List<Notice> result = omen.evaluate(get("https://api.example.com/v1/users", "X-Api-Warn", "retiring"));

        assertThat(result).singleElement().satisfies(n -> assertThat(n.ruleId()).isEqualTo("api-warn"));
        assertThat(delivered).hasSize(1);
        assertThat(logs).filteredOn(r -> r.getMessage().contains("match listener")).singleElement()
                .satisfies(r -> assertThat(r.getThrown()).hasMessage("registry down"));
        assertThat(logs).filteredOn(r -> !r.getMessage().contains("match listener"))
                .singleElement().satisfies(r -> assertThat(r.getMessage()).contains("api-warn"));
    }

    @Test
    void strictModeStillCounts() {
        Omen omen = Omen.builder().rule(apiWarn()).strict().matchListener(new OmenMetrics(registry)).build();

        Throwable thrown = catchThrowable(
                () -> omen.evaluate(get("https://api.example.com/v1/users", "X-Api-Warn", "retiring")));

        assertThat(thrown).isInstanceOf(OmenStrictModeException.class);
        assertThat(registry.get(OmenMetrics.METRIC_NAME).tag("level", "warn").counter().count()).isEqualTo(1.0);
    }

    @Test
    void recordingIntoTheApplicationsRegistry() {
        SimpleMeterRegistry applicationRegistry = new SimpleMeterRegistry();
        Omen omen = Omen.builder().preset(Presets.deprecation())
                .matchListener(new OmenMetrics(applicationRegistry)).build();

        omen.evaluate(get("https://api.example.com/v1/users", "Deprecation", DEPRECATION));

        assertThat(applicationRegistry.find("omen.matches").counter()).isNotNull()
                .satisfies(c -> assertThat(c.count()).isEqualTo(1.0));
        assertThat(registry.getMeters()).isEmpty();
    }

    @Test
    void nullRegistryRejected() {
        assertThat(catchThrowable(() -> new OmenMetrics(null))).isInstanceOf(NullPointerException.class);
    }
}
