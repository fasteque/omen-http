package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.MatchListener;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** spring-boot-starter spec: match listener beans receive every match. */
class MatchListenerBeansTest {

    @Test
    void applicationMatchListenerBean() {
        starterOnly()
                .withPropertyValues("omen.rules.api-warn.header=X-Api-Warn",
                        "omen.rules.api-warn.branches[0].present=true",
                        "omen.rules.api-warn.branches[0].level=warn")
                .withUserConfiguration(OrderedMatchListeners.class)
                .run(context -> {
                    int returned = evaluate(context, "X-Api-Warn", "retiring").size()
                            + evaluate(context, "X-Api-Warn", "retiring").size();
                    assertThat(returned).isEqualTo(1);
                    assertThat(context.getBean(OrderedMatchListeners.class).calls)
                            .containsExactly("first:api-warn", "second:api-warn", "first:api-warn", "second:api-warn");
                });
    }

    @Test
    void notAddedToAUserDefinedOmen() {
        starterOnly().withUserConfiguration(UserOmenAndMatchListener.class).run(context -> {
            assertThat(evaluate(context, "X-Api-Warn", "retiring")).hasSize(1);
            assertThat(context.getBean(UserOmenAndMatchListener.class).calls).isEmpty();
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class OrderedMatchListeners {
        final List<String> calls = new CopyOnWriteArrayList<>();

        // Declared second-first, so the order comes from @Order, not from registration.
        @Bean
        @Order(2)
        MatchListener secondMatchListener() {
            return n -> calls.add("second:" + n.ruleId());
        }

        @Bean
        @Order(1)
        MatchListener firstMatchListener() {
            return n -> calls.add("first:" + n.ruleId());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmenAndMatchListener {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Bean
        Omen userOmen() {
            return Omen.builder().logging(false).rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN)).build();
        }

        @Bean
        MatchListener matchListener() {
            return n -> calls.add(n.ruleId());
        }
    }
}
