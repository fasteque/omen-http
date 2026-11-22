package ch.fasteque.omen.preset;

import ch.fasteque.omen.Omen;
import ch.fasteque.omen.ResponseInfo;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fixtures for preset tests: now is 2026-11-22T00:00:00Z. */
final class PresetTesting {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-22T00:00:00Z"), ZoneOffset.UTC);

    private PresetTesting() {
    }

    static Omen.Builder omen() {
        return Omen.builder().clock(CLOCK).logging(false);
    }

    /** {@code headers} alternates names and values. */
    static ResponseInfo get(String uri, String... headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            map.computeIfAbsent(headers[i], k -> new ArrayList<>()).add(headers[i + 1]);
        }
        return new ResponseInfo("GET", URI.create(uri), 200, map);
    }
}
