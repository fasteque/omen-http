package ch.fasteque.omen.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.ResponseInfo;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.micrometer.OmenMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** spring-boot-starter spec: metrics registered automatically. */
class MetricsAutoConfigurationTest {

    private static final String DEPRECATION = "@1688169599";

    private final MockWebServer server = new MockWebServer();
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
    void start() throws IOException {
        server.start();
        omenLogger.addHandler(capture);
    }

    @AfterEach
    void stop() {
        omenLogger.removeHandler(capture);
        server.close();
    }

    /** The starter with Spring Boot's metrics auto-configuration and a simple registry. */
    private static ApplicationContextRunner withBootMetrics() {
        return new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                OmenAutoConfiguration.class, OmenMetricsAutoConfiguration.class,
                MetricsAutoConfiguration.class, SimpleMetricsExportAutoConfiguration.class,
                CompositeMeterRegistryAutoConfiguration.class));
    }

    private static ResponseInfo deprecated(String path) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("Deprecation", List.of(DEPRECATION));
        return new ResponseInfo("GET", URI.create("https://api.example.com" + path), 200, headers);
    }

    private static Map<String, String> tags(Counter counter) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (Tag tag : counter.getId().getTags()) {
            tags.put(tag.getKey(), tag.getValue());
        }
        return tags;
    }

    private static List<Counter> matches(ApplicationContext context) {
        return List.copyOf(context.getBean(MeterRegistry.class).find("omen.matches").counters());
    }

    @Test
    void counterWithSpringBootMetrics() {
        server.enqueue(new MockResponse.Builder().addHeader("Deprecation", DEPRECATION).body("ok").build());
        server.enqueue(new MockResponse.Builder().addHeader("Deprecation", DEPRECATION).body("ok").build());
        withBootMetrics().withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class)).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(OmenMetrics.class);
            RestClient client = context.getBean(RestClient.Builder.class).baseUrl(server.url("/").toString()).build();
            client.get().uri("/v1/users").retrieve().toBodilessEntity();
            client.get().uri("/v1/users").retrieve().toBodilessEntity();

            assertThat(matches(context)).singleElement().satisfies(c -> {
                assertThat(tags(c)).containsExactlyInAnyOrderEntriesOf(Map.of(
                        "rule", "deprecation", "level", "warn", "host", server.url("/").host()));
                assertThat(c.count()).isEqualTo(2.0);
            });
        });
        assertThat(logs).filteredOn(r -> r.getMessage().contains("deprecation")).hasSize(1);
    }

    @Test
    void metricsSwitchedOff() {
        withBootMetrics().withPropertyValues("omen.metrics.enabled=false").run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(MeterRegistry.class).doesNotHaveBean(OmenMetrics.class);
            assertThat(context.getBean(Omen.class).evaluate(deprecated("/v1/users"))).hasSize(1);
            assertThat(matches(context)).isEmpty();
        });
        assertThat(logs).filteredOn(r -> r.getMessage().contains("deprecation")).hasSize(1);
    }

    @Test
    void omenDisabled() {
        withBootMetrics().withPropertyValues("omen.enabled=false").run(context -> assertThat(context).hasNotFailed()
                .hasSingleBean(MeterRegistry.class).doesNotHaveBean(Omen.class).doesNotHaveBean(OmenMetrics.class));
    }

    @Test
    void endpointTagFromProperties() {
        withBootMetrics().withPropertyValues("omen.metrics.endpoint-tag=true").run(context -> {
            context.getBean(Omen.class).evaluate(deprecated("/v1/users/42"));
            assertThat(matches(context)).singleElement().satisfies(c ->
                    assertThat(tags(c)).containsEntry("endpoint", "GET api.example.com/v1/users/{id}"));
        });
    }

    @Test
    void endpointTagOffByDefault() {
        withBootMetrics().run(context -> {
            context.getBean(Omen.class).evaluate(deprecated("/v1/users/42"));
            assertThat(matches(context)).singleElement().satisfies(c ->
                    assertThat(tags(c)).doesNotContainKey("endpoint"));
        });
    }

    @Test
    void noMeterRegistry() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class,
                        OmenMetricsAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(Omen.class)
                            .doesNotHaveBean(MeterRegistry.class).doesNotHaveBean(OmenMetrics.class);
                    assertThat(context.getBean(Omen.class).evaluate(deprecated("/v1/users"))).hasSize(1);
                });
    }

    @Test
    void micrometerAbsent() {
        withBootMetrics().withClassLoader(new FilteredClassLoader("io.micrometer")).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(Omen.class).doesNotHaveBean(OmenMetrics.class);
            assertThat(context.getBean(Omen.class).evaluate(deprecated("/v1/users"))).hasSize(1);
        });
    }

    @Test
    void severalRegistriesRecordThroughBootsComposite() {
        withBootMetrics().withUserConfiguration(TwoRegistries.class).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(OmenMetrics.class);
            context.getBean(Omen.class).evaluate(deprecated("/v1/users"));
            for (String name : List.of("firstRegistry", "secondRegistry")) {
                MeterRegistry registry = context.getBean(name, MeterRegistry.class);
                assertThat(registry.find("omen.matches").counter()).isNotNull()
                        .satisfies(c -> assertThat(c.count()).isEqualTo(1.0));
            }
        });
    }

    @Test
    void ambiguousRegistriesWithoutPrimaryBackOff() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class,
                        OmenMetricsAutoConfiguration.class))
                .withUserConfiguration(TwoRegistries.class)
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(Omen.class)
                        .doesNotHaveBean(OmenMetrics.class));
    }

    @Test
    void userDefinedOmenBeanIsUnchanged() {
        withBootMetrics().withUserConfiguration(UserOmen.class).run(context -> {
            assertThat(context).hasSingleBean(OmenMetrics.class);
            assertThat(context.getBean(Omen.class)).isSameAs(context.getBean(UserOmen.class).omen);
            context.getBean(Omen.class).evaluate(warn());
            assertThat(matches(context)).isEmpty();
        });
    }

    @Test
    void userDefinedOmenBeanCanAddTheMetrics() {
        withBootMetrics().withUserConfiguration(UserOmenWithMetrics.class).run(context -> {
            context.getBean(Omen.class).evaluate(warn());
            context.getBean(Omen.class).evaluate(warn());
            assertThat(matches(context)).singleElement().satisfies(c -> {
                assertThat(tags(c)).containsEntry("rule", "api-warn");
                assertThat(c.count()).isEqualTo(2.0);
            });
        });
    }

    private static ResponseInfo warn() {
        return new ResponseInfo("GET", URI.create("https://api.example.com/v1/users"), 200,
                Map.of("X-Api-Warn", List.of("retiring")));
    }

    private static Rule.Branches apiWarn() {
        return Rule.header("X-Api-Warn").id("api-warn").whenPresent().log(Level.WARN);
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmen {
        final Omen omen = Omen.builder().logging(false).rule(apiWarn()).build();

        @Bean
        Omen userOmen() {
            return omen;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmenWithMetrics {
        @Bean
        Omen userOmen(OmenMetrics omenMetrics) {
            return Omen.builder().logging(false).rule(apiWarn()).matchListener(omenMetrics).build();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TwoRegistries {
        @Bean
        MeterRegistry firstRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        MeterRegistry secondRegistry() {
            return new SimpleMeterRegistry();
        }
    }
}
