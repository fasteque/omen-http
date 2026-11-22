package ch.fasteque.omen;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The part of an HTTP exchange Omen looks at: request method and URI, response status and response headers.
 *
 * <p>HTTP-client adapters build one per response and pass it to {@link Omen#evaluate(ResponseInfo)}. The headers are
 * copied on construction into an immutable map with case-insensitive names, so the caller's map is never read again
 * or modified. Header names that differ only in case are merged, keeping the order of the values.
 *
 * @param method  the request method, for example {@code GET}
 * @param uri     the request URI
 * @param status  the response status code
 * @param headers the response headers, name to values in the order received
 */
public record ResponseInfo(String method, URI uri, int status, Map<String, List<String>> headers) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if any component, header name, value list or value is {@code null}
     */
    public ResponseInfo {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(headers, "headers");
        TreeMap<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((name, values) -> {
            Objects.requireNonNull(name, "header name");
            Objects.requireNonNull(values, "header values");
            List<String> merged = new ArrayList<>(copy.getOrDefault(name, List.of()));
            for (String value : values) {
                merged.add(Objects.requireNonNull(value, "header value"));
            }
            copy.put(name, List.copyOf(merged));
        });
        headers = Collections.unmodifiableMap(copy);
    }

    /**
     * Returns all values of a response header.
     *
     * @param name the header name, case-insensitive
     * @return the values in the order received; empty if the header is absent
     */
    public List<String> header(String name) {
        return headers.getOrDefault(name, List.of());
    }
}
