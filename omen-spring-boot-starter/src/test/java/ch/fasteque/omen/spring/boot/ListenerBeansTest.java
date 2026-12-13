package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** spring-boot-starter spec: listener beans receive notices. */
class ListenerBeansTest {

    @Test
    void twoListenerBeans() {
        starterOnly().withUserConfiguration(OrderedListeners.class).run(context -> {
            evaluate(context, "Deprecation", "@1688169599");
            assertThat(context.getBean(OrderedListeners.class).calls).containsExactly("first", "second");
        });
    }

    @Test
    void noListenerBeans() {
        starterOnly().run(context -> {
            assertThat(context).hasSingleBean(Omen.class).doesNotHaveBean(NoticeListener.class);
            assertThat(evaluate(context, "Deprecation", "@1688169599")).hasSize(1);
        });
    }

    @Test
    void notAddedToAUserDefinedOmen() {
        starterOnly().withUserConfiguration(UserOmenAndListener.class).run(context -> {
            assertThat(evaluate(context, "X-Api-Warn", "retiring")).hasSize(1);
            assertThat(context.getBean(UserOmenAndListener.class).calls).isEmpty();
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class OrderedListeners {
        final List<String> calls = new CopyOnWriteArrayList<>();

        // Declared second-first, so the order comes from @Order, not from registration.
        @Bean
        @Order(2)
        NoticeListener secondListener() {
            return n -> calls.add("second");
        }

        @Bean
        @Order(1)
        NoticeListener firstListener() {
            return n -> calls.add("first");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmenAndListener {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Bean
        Omen userOmen() {
            return Omen.builder().logging(false).rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN)).build();
        }

        @Bean
        NoticeListener listener() {
            return n -> calls.add(n.ruleId());
        }
    }
}
