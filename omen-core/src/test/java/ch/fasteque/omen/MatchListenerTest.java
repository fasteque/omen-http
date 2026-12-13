package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.builder;
import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.internal.log.LogSink;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/** rule-actions spec: match listeners, and once-suppressed repeats still reaching them. */
class MatchListenerTest {

    private static final String URI = "https://api.example.com/v1/users/42";

    private final TestSupport.RecordingSink sink = new TestSupport.RecordingSink();

    private static Rule.Branches warnOnce() {
        return Rule.header("X-Api-Warn").id("api-warn").whenPresent().log(Level.WARN);
    }

    @Test
    void repeatsStillReachMatchListeners() {
        List<Notice> matches = new CopyOnWriteArrayList<>();
        List<Notice> notices = new CopyOnWriteArrayList<>();
        Omen omen = builder(sink).rule(warnOnce()).listener(notices::add).matchListener(matches::add).build();

        for (int i = 0; i < 3; i++) {
            omen.evaluate(get(URI, "X-Api-Warn", "retiring"));
        }

        assertThat(notices).hasSize(1);
        assertThat(matches).hasSize(3);
        assertThat(sink.at(System.Logger.Level.WARNING)).hasSize(1);
    }

    @Test
    void everyMatchIsDelivered() {
        List<Notice> matches = new CopyOnWriteArrayList<>();
        Omen omen = builder(sink).rule(warnOnce()).matchListener(matches::add).build();

        int returned = omen.evaluate(get(URI, "X-Api-Warn", "retiring")).size()
                + omen.evaluate(get(URI, "X-Api-Warn", "retiring")).size();

        assertThat(returned).isEqualTo(1);
        assertThat(matches).hasSize(2).allSatisfy(n -> {
            assertThat(n.ruleId()).isEqualTo("api-warn");
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.key()).isEqualTo("GET api.example.com/v1/users/{id}");
            assertThat(n.values()).containsExactly("retiring");
        });
    }

    @Test
    void calledBeforeNoticeListenersAndLogging() {
        List<String> calls = new CopyOnWriteArrayList<>();
        LogSink orderedSink = (level, message, thrown) -> calls.add("log");
        Omen omen = Omen.builder().clock(TestSupport.CLOCK).logSink(orderedSink).rule(warnOnce())
                .listener(n -> calls.add("notice"))
                .matchListener(n -> calls.add("match1"))
                .matchListener(n -> calls.add("match2"))
                .build();

        omen.evaluate(get(URI, "X-Api-Warn", "retiring"));

        assertThat(calls).containsExactly("match1", "match2", "log", "notice");
    }

    @Test
    void strictMode() {
        List<String> calls = new CopyOnWriteArrayList<>();
        Omen omen = builder(sink).rule(warnOnce()).strict().matchListener(n -> calls.add(n.ruleId())).build();

        Throwable thrown = catchThrowable(() -> omen.evaluate(get(URI, "X-Api-Warn", "retiring")));

        assertThat(thrown).isInstanceOf(OmenStrictModeException.class);
        assertThat(calls).containsExactly("api-warn");
    }

    @Test
    void noMatch() {
        List<Notice> matches = new CopyOnWriteArrayList<>();
        Omen omen = builder(sink).rule(warnOnce()).matchListener(matches::add).build();

        omen.evaluate(get(URI, "X-Other", "x"));

        assertThat(matches).isEmpty();
    }

    @Test
    void throwingMatchListener() {
        List<Notice> second = new CopyOnWriteArrayList<>();
        List<Notice> notices = new CopyOnWriteArrayList<>();
        MatchListener failing = n -> {
            throw new IllegalStateException("boom");
        };
        Omen omen = builder(sink).rule(Rule.header("X-Api-Warn").id("api-warn").whenPresent().log(Level.WARN).always())
                .matchListener(failing).matchListener(second::add).listener(notices::add).build();

        List<Notice> first = omen.evaluate(get(URI, "X-Api-Warn", "retiring"));
        List<Notice> again = omen.evaluate(get(URI, "X-Api-Warn", "retiring"));

        assertThat(first).hasSize(1);
        assertThat(again).hasSize(1);
        assertThat(second).hasSize(2);
        assertThat(notices).hasSize(2);
        assertThat(sink.at(System.Logger.Level.WARNING))
                .filteredOn(r -> r.message().contains("match listener"))
                .singleElement()
                .satisfies(r -> assertThat(r.thrown()).hasMessage("boom"));
    }

    @Test
    void nullMatchListenerRejected() {
        assertThat(catchThrowable(() -> Omen.builder().matchListener(null)))
                .isInstanceOf(NullPointerException.class);
    }
}
