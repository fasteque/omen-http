package ch.fasteque.omen.spring.boot;

import ch.fasteque.omen.micrometer.OmenMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for Omen metrics: an {@link OmenMetrics} bean recording the {@code omen.matches} counter in the
 * application's {@link MeterRegistry}, when Micrometer is on the classpath and the context has a single or primary
 * registry.
 *
 * <p>{@link OmenAutoConfiguration} adds it to the auto-configured {@code Omen} like any match listener bean. An
 * application that defines its own {@code Omen} bean can add it with {@code matchListener(omenMetrics)}. Setting
 * {@code omen.metrics.enabled=false} or {@code omen.enabled=false} turns it off.
 */
@AutoConfiguration(afterName = "org.springframework.boot.micrometer.metrics.autoconfigure."
        + "CompositeMeterRegistryAutoConfiguration")
@ConditionalOnBooleanProperty(name = {"omen.enabled", "omen.metrics.enabled"}, matchIfMissing = true)
@ConditionalOnClass({MeterRegistry.class, OmenMetrics.class})
@ConditionalOnSingleCandidate(MeterRegistry.class)
@EnableConfigurationProperties(OmenProperties.class)
public final class OmenMetricsAutoConfiguration {

    /** Created by Spring Boot. */
    public OmenMetricsAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean
    OmenMetrics omenMetrics(MeterRegistry registry, OmenProperties properties) {
        return OmenMetrics.builder(registry).endpointTag(properties.getMetrics().isEndpointTag()).build();
    }
}
