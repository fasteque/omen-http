package ch.fasteque.omen;

import ch.fasteque.omen.internal.log.LogSink;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared fixtures: a fixed clock, response construction and a recording log sink. */
final class TestSupport {

    static final Instant NOW = Instant.parse("2026-11-22T00:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private TestSupport() {
    }

    /** Builds a response; {@code headers} alternates names and values, repeated names add values. */
    static ResponseInfo response(String method, String uri, String... headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            map.computeIfAbsent(headers[i], k -> new ArrayList<>()).add(headers[i + 1]);
        }
        return new ResponseInfo(method, URI.create(uri), 200, map);
    }

    static ResponseInfo get(String uri, String... headers) {
        return response("GET", uri, headers);
    }

    /** A builder with the fixed clock and a recording sink. */
    static Omen.Builder builder(RecordingSink sink) {
        return Omen.builder().clock(CLOCK).logSink(sink);
    }

    record LogRecord(System.Logger.Level level, String message, Throwable thrown) {
    }

    /** Thread-safe sink that keeps every record. */
    static final class RecordingSink implements LogSink {
        private final List<LogRecord> records = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void log(System.Logger.Level level, String message, Throwable thrown) {
            records.add(new LogRecord(level, message, thrown));
        }

        List<LogRecord> records() {
            synchronized (records) {
                return List.copyOf(records);
            }
        }

        List<LogRecord> at(System.Logger.Level level) {
            return records().stream().filter(r -> r.level() == level).toList();
        }
    }
}
