package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.TestSupport.RecordingSink;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OmenBuilderTest {

    @Test
    void duplicateRuleIdFailsAndNamesTheId() {
        Omen.Builder builder = Omen.builder()
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .rule(Rule.header("x-api-warn").whenEquals("a").log(Level.INFO));
        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("x-api-warn");
    }

    @Test
    void ruleAndPresetAreAliases() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .preset(Rule.header("X-A").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-B").whenPresent().log(Level.WARN).build())
                .build();
        assertThat(omen.evaluate(get("https://e.com/", "X-A", "1", "X-B", "1"))).extracting(Notice::ruleId)
                .containsExactly("x-a", "x-b");
    }

    @Test
    void defaults() {
        // A plain instance: system clock, logging on, not strict, default key, once by default.
        Omen omen = Omen.builder().logSink(new RecordingSink())
                .rule(Rule.header("X-A").whenPresent().log(Level.ERROR))
                .build();
        Instant before = Instant.now();
        Notice notice = omen.evaluate(get("https://e.com/v1/users/1", "X-A", "1")).get(0);
        assertThat(notice.timestamp()).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
        assertThat(notice.key()).isEqualTo("GET e.com/v1/users/{id}");
        assertThat(omen.evaluate(get("https://e.com/v1/users/1", "X-A", "1"))).isEmpty();
        assertThat(Omen.DEFAULT_MAX_DEDUP_KEYS).isEqualTo(10_000);
    }

    @Test
    void emptyInstanceIsAllowed() {
        assertThat(Omen.builder().build().evaluate(get("https://e.com/", "X-A", "1"))).isEmpty();
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatThrownBy(() -> Omen.builder().rule(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Omen.builder().listener(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Omen.builder().clock(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Omen.builder().strict(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Omen.builder().build().evaluate(null)).isInstanceOf(NullPointerException.class);
    }
}
