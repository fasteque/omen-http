package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ch.fasteque.omen.TestSupport.RecordingSink;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrictModeTest {

    private static final String URI = "https://api.example.com/v1/users";

    @Test
    void matchingResponseFailsWithoutLogging() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        Omen omen = TestSupport.builder(sink).strict().listener(heard::add)
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .build();

        OmenStrictModeException e = catchThrowableOfType(OmenStrictModeException.class,
                () -> omen.evaluate(get(URI, "X-Api-Warn", "retiring")));

        assertThat(e.notices()).singleElement().satisfies(n -> {
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.values()).containsExactly("retiring");
        });
        assertThat(e).hasMessageContaining("x-api-warn");
        assertThat(sink.records()).isEmpty();
        assertThat(heard).hasSize(1);
    }

    @Test
    void allFailingNoticesOfTheResponseAreCarried() {
        Omen omen = TestSupport.builder(new RecordingSink()).strict()
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-B").whenPresent().log(Level.ERROR))
                .build();
        OmenStrictModeException e = catchThrowableOfType(OmenStrictModeException.class,
                () -> omen.evaluate(get(URI, "X-A", "1", "X-B", "1")));
        assertThat(e.notices()).extracting(Notice::ruleId).containsExactly("x-a", "x-b");
    }

    @Test
    void belowDefaultMinimumDoesNotFailAndIsLogged() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink).strict()
                .rule(Rule.header("X-A").whenPresent().log(Level.INFO))
                .build();
        assertThat(omen.evaluate(get(URI, "X-A", "1"))).hasSize(1);
        assertThat(sink.records()).singleElement()
                .satisfies(r -> assertThat(r.level()).isEqualTo(System.Logger.Level.INFO));
    }

    @Test
    void lowerMinimumLevel() {
        Omen omen = TestSupport.builder(new RecordingSink()).strict(Level.DEBUG)
                .rule(Rule.header("X-A").whenPresent().log(Level.INFO))
                .build();
        OmenStrictModeException e = catchThrowableOfType(OmenStrictModeException.class,
                () -> omen.evaluate(get(URI, "X-A", "1")));
        assertThat(e.notices()).extracting(Notice::level).containsExactly(Level.INFO);
    }

    @Test
    void everyRepeatFailsEvenForOnceBranches() {
        Omen omen = TestSupport.builder(new RecordingSink()).strict()
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN).once())
                .build();
        assertThatThrownBy(() -> omen.evaluate(get(URI, "X-A", "1"))).isInstanceOf(OmenStrictModeException.class);
        assertThatThrownBy(() -> omen.evaluate(get(URI, "X-A", "1"))).isInstanceOf(OmenStrictModeException.class);
    }

    @Test
    void malformedHeaderNeverFails() {
        Omen omen = TestSupport.builder(new RecordingSink()).strict(Level.DEBUG)
                .rule(Rule.header("Sunset").whenDateInPast().log(Level.ERROR))
                .build();
        assertThat(omen.evaluate(get(URI, "Sunset", "next tuesday"))).isEmpty();
    }

    @Test
    void nonStrictNeverThrows() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-A").whenPresent().log(Level.ERROR))
                .build();
        assertThat(omen.evaluate(get(URI, "X-A", "1"))).hasSize(1);
    }
}
