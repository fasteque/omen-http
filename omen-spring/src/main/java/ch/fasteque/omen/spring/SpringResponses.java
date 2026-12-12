package ch.fasteque.omen.spring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.HttpHeaders;

/**
 * Helpers shared by both adapters. Only {@code spring-web} and JDK types appear here, so the blocking adapter never
 * links against WebFlux or Reactor.
 */
final class SpringResponses {

    private static final System.Logger LOGGER = System.getLogger("ch.fasteque.omen");

    private SpringResponses() {
    }

    /** Copies response headers into a name-to-values map, keeping order and repeated values. */
    static Map<String, List<String>> headers(HttpHeaders headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        headers.forEach((name, values) -> map.put(name, List.copyOf(values)));
        return map;
    }

    /** Logs an unexpected adapter failure at WARNING, the first time only for the given flag. */
    static void warnOnce(AtomicBoolean logged, String client, Exception failure) {
        if (logged.compareAndSet(false, true)) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Omen could not evaluate a " + client + " response; the call continues unaffected", failure);
        }
    }
}
