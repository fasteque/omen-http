package ch.fasteque.omen.spring;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Shared fixtures for the Spring adapter tests. */
final class TestSupport {

    static final String JSON = "{\"id\":1}";

    private TestSupport() {
    }

    /** An Omen builder with a fixed clock, logging off, and an instance listener collecting into {@code notices}. */
    static Omen.Builder omen(List<Notice> notices) {
        return Omen.builder()
                .clock(Clock.fixed(Instant.parse("2026-11-22T00:00:00Z"), ZoneOffset.UTC))
                .logging(false)
                .listener(notices::add);
    }

    /** Rule (present → WARN, always) on {@code X-Api-Warn}. */
    static Omen apiWarn(List<Notice> notices) {
        return omen(notices).rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).always()).build();
    }

    /** Strict Omen with rule (present → WARN) on {@code X-Api-Warn}. */
    static Omen strictApiWarn() {
        return Omen.builder().rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN)).strict().build();
    }

    /** Strict Omen whose only rule produces INFO, below the default strict minimum. */
    static Omen strictInfoOnly() {
        return Omen.builder().rule(Rule.header("X-Api-Info").whenPresent().log(Level.INFO))
                .logging(false).strict().build();
    }

    /** Records what is logged on {@code ch.fasteque.omen} while {@link #run(ThrowingRunnable)} runs. */
    static List<LogRecord> captureOmenLog(ThrowingRunnable action) throws Exception {
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger("ch.fasteque.omen");
        boolean useParent = logger.getUseParentHandlers();
        logger.addHandler(handler);
        logger.setUseParentHandlers(false);
        try {
            action.run();
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(useParent);
        }
        return records;
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Exception;
    }
}
