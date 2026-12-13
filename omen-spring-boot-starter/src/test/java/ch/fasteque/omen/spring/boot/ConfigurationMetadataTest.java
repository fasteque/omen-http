package ch.fasteque.omen.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.configurationmetadata.ConfigurationMetadataProperty;
import org.springframework.boot.configurationmetadata.ConfigurationMetadataRepositoryJsonBuilder;
import org.springframework.boot.configurationmetadata.ValueHint;

/** spring-boot-starter spec: configuration metadata. */
class ConfigurationMetadataTest {

    private static Map<String, ConfigurationMetadataProperty> properties;

    @BeforeAll
    static void load() throws IOException {
        try (InputStream json = ConfigurationMetadataTest.class
                .getResourceAsStream("/META-INF/spring-configuration-metadata.json")) {
            assertThat(json).as("generated metadata on the class path").isNotNull();
            properties = ConfigurationMetadataRepositoryJsonBuilder.create(json).build().getAllProperties();
        }
    }

    @Test
    void metadataPresent() {
        assertThat(properties).containsOnlyKeys(
                "omen.enabled", "omen.logging",
                "omen.strict.enabled", "omen.strict.minimum-level",
                "omen.deprecation.enabled", "omen.deprecation.sunset-within", "omen.deprecation.sunset-once",
                "omen.rate-limit.enabled", "omen.rate-limit.below", "omen.rate-limit.level", "omen.rate-limit.once",
                "omen.rules", "omen.metrics.enabled", "omen.metrics.endpoint-tag");
        assertThat(properties.values()).allSatisfy(p -> assertThat(p.getDescription()).as(p.getId()).isNotBlank());
    }

    @Test
    void levelsListTheirValues() {
        String[] levels = Arrays.stream(Level.values()).map(l -> l.name().toLowerCase(Locale.ROOT))
                .toArray(String[]::new);
        for (String key : new String[] {"omen.strict.minimum-level", "omen.rate-limit.level"}) {
            assertThat(properties.get(key).getHints().getValueHints()).extracting(ValueHint::getValue)
                    .as(key).containsExactly((Object[]) levels);
        }
    }

    @Test
    void defaultsDocumented() {
        assertThat(properties.get("omen.rate-limit.below").getDefaultValue()).isEqualTo(10);
        assertThat(properties.get("omen.rate-limit.enabled").getDefaultValue()).isEqualTo(false);
        assertThat(properties.get("omen.deprecation.enabled").getDefaultValue()).isEqualTo(true);
        assertThat(properties.get("omen.deprecation.sunset-within").getDefaultValue()).isEqualTo("30d");
        assertThat(properties.get("omen.enabled").getDefaultValue()).isEqualTo(true);
    }

    @Test
    void metricsDefaultsDocumented() {
        assertThat(properties.get("omen.metrics.enabled").getDefaultValue()).isEqualTo(true);
        assertThat(properties.get("omen.metrics.endpoint-tag").getDefaultValue()).isEqualTo(false);
        assertThat(properties.get("omen.metrics.enabled").getDescription()).contains("omen.matches");
    }
}
