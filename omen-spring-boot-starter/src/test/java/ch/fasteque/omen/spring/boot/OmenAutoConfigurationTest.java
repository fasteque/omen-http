package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** spring-boot-starter spec: Omen instance by default, global switch, user-defined Omen bean takes precedence. */
class OmenAutoConfigurationTest {

    @Test
    void zeroConfiguration() {
        starterOnly().run(context -> {
            assertThat(context).hasSingleBean(Omen.class);
            assertThat(evaluate(context, "Deprecation", "@1688169599")).singleElement().satisfies(n -> {
                assertThat(n.ruleId()).isEqualTo("deprecation");
                assertThat(n.level()).isEqualTo(Level.WARN);
            });
        });
    }

    @Test
    void rateLimitPresetOffByDefault() {
        starterOnly().run(context -> assertThat(evaluate(context, "RateLimit-Remaining", "3")).isEmpty());
    }

    @Test
    void disabled() {
        starterOnly().withPropertyValues("omen.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Omen.class));
    }

    @Test
    void backingOff() {
        starterOnly().withUserConfiguration(UserOmen.class).withPropertyValues("omen.strict.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(Omen.class);
                    assertThat(context.getBean(Omen.class)).isSameAs(context.getBean(UserOmen.class).omen);
                    // Not strict: a WARN notice comes back instead of an exception.
                    assertThat(evaluate(context, "X-Api-Warn", "retiring")).singleElement()
                            .satisfies(n -> assertThat(n.level()).isEqualTo(Level.WARN));
                    // The starter's properties are ignored: no deprecation preset on the user's instance.
                    assertThat(evaluate(context, "Deprecation", "@1688169599")).isEmpty();
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmen {
        final Omen omen = Omen.builder()
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).always())
                .logging(false)
                .build();

        @Bean
        Omen userOmen() {
            return omen;
        }
    }
}
