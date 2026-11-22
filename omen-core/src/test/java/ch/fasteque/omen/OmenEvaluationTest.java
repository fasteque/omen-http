package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.NOW;
import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.TestSupport.RecordingSink;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OmenEvaluationTest {

    private static final String USERS_42 = "https://api.example.com/v1/users/42";

    @Test
    void noticeContent() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .build();
        Notice n = omen.evaluate(get(USERS_42, "X-Api-Warn", "retiring")).get(0);
        assertThat(n.ruleId()).isEqualTo("x-api-warn");
        assertThat(n.level()).isEqualTo(Level.WARN);
        assertThat(n.header()).isEqualTo("X-Api-Warn");
        assertThat(n.values()).containsExactly("retiring");
        assertThat(n.method()).isEqualTo("GET");
        assertThat(n.uri()).isEqualTo(URI.create(USERS_42));
        assertThat(n.status()).isEqualTo(200);
        assertThat(n.key()).isEqualTo("GET api.example.com/v1/users/{id}");
        assertThat(n.timestamp()).isEqualTo(NOW);
        assertThat(n.message()).contains("X-Api-Warn", "retiring");
        assertThat(n.attributes()).isEmpty();
    }

    @Test
    void noticesInRuleOrderAndNothingWhenNothingMatches() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        Omen omen = TestSupport.builder(sink)
                .rule(Rule.header("X-B").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-A").whenPresent().log(Level.INFO))
                .listener(heard::add)
                .build();
        assertThat(omen.evaluate(get(USERS_42, "X-A", "1", "X-B", "1"))).extracting(Notice::ruleId)
                .containsExactly("x-b", "x-a");
        assertThat(heard).extracting(Notice::ruleId).containsExactly("x-b", "x-a");

        int logged = sink.records().size();
        heard.clear();
        assertThat(omen.evaluate(get(USERS_42, "X-C", "1"))).isEmpty();
        assertThat(sink.records()).hasSize(logged);
        assertThat(heard).isEmpty();
    }

    @Test
    void errorBranchIsLoggedAtPlatformError() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink).rule(Rule.header("X-A").whenPresent().log(Level.ERROR)).build();
        Notice n = omen.evaluate(get(USERS_42, "X-A", "1")).get(0);
        assertThat(sink.records()).singleElement().satisfies(r -> {
            assertThat(r.level()).isEqualTo(System.Logger.Level.ERROR);
            assertThat(r.message()).contains(n.message(), "x-a", n.key());
        });
    }

    @Test
    void onceSuppressesLoggingDeliveryAndReturn() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        Omen omen = TestSupport.builder(sink).listener(heard::add)
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .build();
        int returned = 0;
        for (int i = 0; i < 3; i++) {
            returned += omen.evaluate(get(USERS_42, "X-A", "1")).size();
        }
        assertThat(returned).isEqualTo(1);
        assertThat(heard).hasSize(1);
        assertThat(sink.records()).hasSize(1);
    }

    @Test
    void alwaysRepeats() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        Omen omen = TestSupport.builder(sink).listener(heard::add)
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN).always())
                .build();
        int returned = 0;
        for (int i = 0; i < 3; i++) {
            returned += omen.evaluate(get(USERS_42, "X-A", "1")).size();
        }
        assertThat(returned).isEqualTo(3);
        assertThat(heard).hasSize(3);
        assertThat(sink.records()).hasSize(3);
    }

    @Test
    void escalationIsNotSuppressedByAnEarlierLowerLevel() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("Sunset")
                        .whenDateWithin(Duration.ofDays(30)).log(Level.ERROR).once()
                        .whenPresent().log(Level.WARN).once())
                .build();
        assertThat(omen.evaluate(get(USERS_42, "Sunset", "Thu, 10 Jun 2027 00:00:00 GMT")))
                .extracting(Notice::level).containsExactly(Level.WARN);
        assertThat(omen.evaluate(get(USERS_42, "Sunset", "Fri, 27 Nov 2026 00:00:00 GMT")))
                .extracting(Notice::level).containsExactly(Level.ERROR);
        assertThat(omen.evaluate(get(USERS_42, "Sunset", "Fri, 27 Nov 2026 00:00:00 GMT"))).isEmpty();
    }

    @Test
    void instanceListenersRunBeforeRuleListenersInRegistrationOrder() {
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        Omen omen = TestSupport.builder(new RecordingSink())
                .listener(n -> calls.add("instance1:" + n.ruleId()))
                .listener(n -> calls.add("instance2:" + n.ruleId()))
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN)
                        .listener(n -> calls.add("rule-a1"))
                        .listener(n -> calls.add("rule-a2")))
                .rule(Rule.header("X-B").whenPresent().log(Level.WARN))
                .build();
        omen.evaluate(get(USERS_42, "X-A", "1", "X-B", "1"));
        assertThat(calls).containsExactly("instance1:x-a", "instance2:x-a", "rule-a1", "rule-a2",
                "instance1:x-b", "instance2:x-b");
    }

    @Test
    void listenersRunAfterLogging() {
        RecordingSink sink = new RecordingSink();
        List<Integer> recordsSeenByListener = new ArrayList<>();
        Omen omen = TestSupport.builder(sink).listener(n -> recordsSeenByListener.add(sink.records().size()))
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .build();
        omen.evaluate(get(USERS_42, "X-A", "1"));
        assertThat(recordsSeenByListener).containsExactly(1);
    }

    @Test
    void loggingCanBeTurnedOffButDiagnosticsRemain() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        Omen omen = TestSupport.builder(sink).logging(false).listener(heard::add)
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-B").whenBelow(5).log(Level.WARN))
                .build();
        assertThat(omen.evaluate(get(USERS_42, "X-A", "1", "X-B", "lots"))).hasSize(1);
        assertThat(heard).hasSize(1);
        assertThat(sink.records()).singleElement()
                .satisfies(r -> assertThat(r.level()).isEqualTo(System.Logger.Level.DEBUG));
    }

    @Test
    void failingListenerIsContained() {
        RecordingSink sink = new RecordingSink();
        List<Notice> heard = new ArrayList<>();
        NoticeListener failing = n -> {
            throw new IllegalStateException("boom");
        };
        Omen omen = TestSupport.builder(sink).logging(false).listener(failing).listener(heard::add)
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN).always())
                .build();

        assertThat(omen.evaluate(get(USERS_42, "X-A", "1"))).hasSize(1);
        assertThat(omen.evaluate(get(USERS_42, "X-A", "1"))).hasSize(1);

        assertThat(heard).hasSize(2);
        assertThat(sink.at(System.Logger.Level.WARNING)).singleElement().satisfies(r -> {
            assertThat(r.message()).contains("listener", "x-a");
            assertThat(r.thrown()).hasMessage("boom");
        });
    }

    @Test
    void unexpectedRuleFailureIsContained() {
        RecordingSink sink = new RecordingSink();
        Rule broken = ch.fasteque.omen.internal.eval.RuleFactory.instance().create("broken", context -> {
            throw new IllegalStateException("bug");
        }, List.of());
        Omen omen = TestSupport.builder(sink).logging(false)
                .rule(broken)
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN).always())
                .build();

        assertThat(omen.evaluate(get(USERS_42, "X-A", "1"))).extracting(Notice::ruleId).containsExactly("x-a");
        assertThat(omen.evaluate(get(USERS_42, "X-A", "1"))).extracting(Notice::ruleId).containsExactly("x-a");
        assertThat(sink.at(System.Logger.Level.WARNING)).singleElement()
                .satisfies(r -> assertThat(r.message()).contains("broken"));
    }

    @Test
    void headersUntouched() {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("X-A", new ArrayList<>(List.of("1")));
        headers.put("Sunset", new ArrayList<>(List.of("garbage")));
        Map<String, List<String>> snapshot = Map.of("X-A", List.of("1"), "Sunset", List.of("garbage"));
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .rule(Rule.header("Sunset").whenDateInPast().log(Level.ERROR))
                .build();
        omen.evaluate(new ResponseInfo("GET", URI.create(USERS_42), 200, headers));
        assertThat(headers).isEqualTo(snapshot);
    }

    @Test
    void concurrentEvaluationEmitsExactlyOnce() throws Exception {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).once())
                .build();
        assertThat(DeduplicationTest.raceCount(omen)).isEqualTo(1);
    }
}
