package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;

/** The README's Spring Boot application.yml example binds completely and configures Omen as described. */
class ReadmeExampleTest {

    private static List<PropertySource<?>> example;

    @BeforeAll
    static void loadExample() throws IOException {
        String readme = Files.readString(Path.of(System.getProperty("readme.path")), StandardCharsets.UTF_8);
        int section = readme.indexOf("\n## Spring Boot\n");
        assertThat(section).as("README has a Spring Boot section").isPositive();
        int start = readme.indexOf("```yaml\n", section) + "```yaml\n".length();
        int end = readme.indexOf("```", start);
        assertThat(start).as("Spring Boot section has a yaml block").isGreaterThan(section + "```yaml\n".length());
        byte[] yaml = readme.substring(start, end).getBytes(StandardCharsets.UTF_8);
        example = new YamlPropertySourceLoader().load("README application.yml", new ByteArrayResource(yaml));
    }

    @Test
    void everyKeyBinds() {
        StandardEnvironment environment = new StandardEnvironment();
        example.forEach(environment.getPropertySources()::addFirst);
        ConfigurationPropertySources.attach(environment);

        // Fails on any key under omen that does not map to a property, which Boot otherwise ignores silently.
        OmenProperties bound = Binder.get(environment)
                .bind("omen", Bindable.of(OmenProperties.class), new NoUnboundElementsBindHandler(BindHandler.DEFAULT))
                .get();

        assertThat(bound.getRateLimit().isEnabled()).isTrue();
        assertThat(bound.getRules()).containsOnlyKeys("retirement");
    }

    @Test
    void exampleConfiguresOmen() {
        starterOnly()
                .withInitializer(context -> example.forEach(context.getEnvironment().getPropertySources()::addFirst))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(evaluate(context, "X-Api-Retirement", "Sat, 31 Dec 2050 23:59:59 GMT"))
                            .extracting(Notice::ruleId, Notice::level)
                            .containsExactly(org.assertj.core.groups.Tuple.tuple("retirement", Level.INFO));
                    assertThat(evaluate(context, "RateLimit-Remaining", "40")).extracting(Notice::ruleId)
                            .containsExactly("rate-limit");
                    assertThat(evaluate(context, "RateLimit-Remaining", "40")).as("once").isEmpty();
                });
    }
}
