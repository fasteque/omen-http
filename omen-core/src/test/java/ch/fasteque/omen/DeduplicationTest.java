package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.get;
import static ch.fasteque.omen.TestSupport.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.TestSupport.RecordingSink;
import ch.fasteque.omen.internal.dedup.SeenKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DeduplicationTest {

    private static Omen.Builder onceRule(RecordingSink sink) {
        return TestSupport.builder(sink).rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).once());
    }

    @Test
    void differentEndpointsAreNotSuppressed() {
        Omen omen = onceRule(new RecordingSink()).build();
        assertThat(omen.evaluate(get("https://e.com/v1/users/1", "X-Api-Warn", "x"))).hasSize(1);
        assertThat(omen.evaluate(get("https://e.com/v1/orders/1", "X-Api-Warn", "x"))).hasSize(1);
        assertThat(omen.evaluate(get("https://e.com/v1/orders/2", "X-Api-Warn", "x"))).isEmpty();
    }

    @Test
    void differentMethodsAreNotSuppressed() {
        Omen omen = onceRule(new RecordingSink()).build();
        assertThat(omen.evaluate(response("GET", "https://e.com/v1/users", "X-Api-Warn", "x"))).hasSize(1);
        assertThat(omen.evaluate(response("POST", "https://e.com/v1/users", "X-Api-Warn", "x"))).hasSize(1);
    }

    @Test
    void differentRulesAndLevelsAreNotSuppressed() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-A").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-B").whenPresent().log(Level.WARN))
                .rule(Rule.header("X-C").whenEquals("bad").log(Level.ERROR).whenPresent().log(Level.WARN))
                .build();
        assertThat(omen.evaluate(get("https://e.com/", "X-A", "1", "X-B", "1", "X-C", "ok"))).hasSize(3);
        assertThat(omen.evaluate(get("https://e.com/", "X-C", "bad"))).extracting(Notice::level)
                .containsExactly(Level.ERROR);
    }

    @Test
    void separateInstancesDoNotShareMemory() {
        Omen a = onceRule(new RecordingSink()).build();
        Omen b = onceRule(new RecordingSink()).build();
        assertThat(a.evaluate(get("https://e.com/x", "X-Api-Warn", "x"))).hasSize(1);
        assertThat(b.evaluate(get("https://e.com/x", "X-Api-Warn", "x"))).hasSize(1);
    }

    @Test
    void pluggableKeyFunction() {
        Omen omen = onceRule(new RecordingSink()).keyFunction((method, uri) -> uri.getHost()).build();
        List<Notice> first = omen.evaluate(get("https://e.com/a", "X-Api-Warn", "x"));
        assertThat(first).extracting(Notice::key).containsExactly("e.com");
        assertThat(omen.evaluate(get("https://e.com/b", "X-Api-Warn", "x"))).isEmpty();
    }

    @Test
    void failingKeyFunctionFallsBackToDefault() {
        RecordingSink sink = new RecordingSink();
        Omen omen = onceRule(sink).keyFunction((method, uri) -> {
            throw new IllegalStateException("boom");
        }).build();
        assertThat(omen.evaluate(get("https://e.com/a/1", "X-Api-Warn", "x")))
                .extracting(Notice::key).containsExactly("GET e.com/a/{id}");
        assertThat(sink.at(System.Logger.Level.WARNING))
                .filteredOn(r -> r.message().contains("key function")).hasSize(1);
        omen.evaluate(get("https://e.com/b", "X-Api-Warn", "x"));
        assertThat(sink.at(System.Logger.Level.WARNING))
                .filteredOn(r -> r.message().contains("key function")).hasSize(1);
    }

    @Test
    void boundReachedClearsMemory() {
        RecordingSink sink = new RecordingSink();
        Omen omen = onceRule(sink).maxDedupKeys(2).build();
        int emitted = 0;
        for (String endpoint : List.of("a", "b", "c", "a")) {
            emitted += omen.evaluate(get("https://e.com/" + endpoint, "X-Api-Warn", "x")).size();
        }
        assertThat(emitted).isEqualTo(4);
        assertThat(sink.at(System.Logger.Level.DEBUG))
                .anySatisfy(r -> assertThat(r.message()).contains("de-duplication memory", "cleared"));
    }

    @Test
    void invalidBoundIsRejected() {
        assertThatThrownBy(() -> Omen.builder().maxDedupKeys(0).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SeenKeys(-1, () -> { })).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void storeStaysBounded() {
        AtomicInteger resets = new AtomicInteger();
        SeenKeys keys = new SeenKeys(3, resets::incrementAndGet);
        for (int i = 0; i < 10; i++) {
            assertThat(keys.firstTime("k" + i)).isTrue();
            assertThat(keys.size()).isLessThanOrEqualTo(3);
        }
        assertThat(keys.firstTime("k9")).isFalse();
        assertThat(resets.get()).isEqualTo(3);
    }

    @Test
    void raceOnFirstSightEmitsExactlyOnce() throws Exception {
        for (int round = 0; round < 50; round++) {
            Omen omen = onceRule(new RecordingSink()).build();
            assertThat(raceCount(omen)).isEqualTo(1);
        }
    }

    /** Lets 16 threads evaluate the same matching response at the same moment and counts the notices. */
    static int raceCount(Omen omen) throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return omen.evaluate(get("https://e.com/v1/users/1", "X-Api-Warn", "x")).size();
                }));
            }
            ready.await();
            start.countDown();
            int total = 0;
            for (Future<Integer> f : results) {
                total += f.get(10, TimeUnit.SECONDS);
            }
            return total;
        } finally {
            pool.shutdownNow();
        }
    }
}
