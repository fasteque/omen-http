package ch.fasteque.omen;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What Omen reports when a rule matches a response. Notices are logged, delivered to listeners, returned from
 * {@link Omen#evaluate(ResponseInfo)} and carried by {@link OmenStrictModeException}.
 *
 * @param ruleId     identifier of the rule that matched
 * @param level      level of the matching branch
 * @param header     name of the header the notice is about, as the rule spells it
 * @param values     values of that header in the response
 * @param method     request method
 * @param uri        request URI
 * @param status     response status code
 * @param key        endpoint key used for de-duplication, see {@link EndpointKeyFunction}
 * @param timestamp  evaluation instant, from the clock Omen was built with
 * @param message    human-readable description
 * @param attributes rule-specific details, for example parsed dates; read-only, in insertion order
 */
public record Notice(
        String ruleId,
        Level level,
        String header,
        List<String> values,
        String method,
        URI uri,
        int status,
        String key,
        Instant timestamp,
        String message,
        Map<String, String> attributes) {

    /** Makes defensive, read-only copies of the collections. */
    public Notice {
        values = List.copyOf(values);
        attributes = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(attributes));
    }
}
