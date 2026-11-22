package ch.fasteque.omen;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Computes the endpoint part of the key that decides whether a {@code once} branch has already fired. Omen always
 * adds the rule identifier and the branch level, so a key function only has to identify the endpoint.
 */
@FunctionalInterface
public interface EndpointKeyFunction {

    /**
     * Returns the endpoint key of a request.
     *
     * @param method the request method
     * @param uri    the request URI
     * @return the key; requests with equal keys count as the same endpoint
     */
    String key(String method, URI uri);

    /**
     * Returns the default key function: upper-cased method, a space, lower-cased host (with the port only if it is not
     * the scheme default), and the path without query or fragment, where every segment made only of decimal digits
     * or holding a UUID becomes {@code {id}} and a trailing slash is removed. For example,
     * {@code get https://API.example.com/v1/users/42/?x=1} becomes {@code GET api.example.com/v1/users/{id}}.
     *
     * @return the default key function
     */
    static EndpointKeyFunction defaultFunction() {
        return DefaultKey.INSTANCE;
    }
}

/** The default {@link EndpointKeyFunction}. */
final class DefaultKey implements EndpointKeyFunction {

    static final DefaultKey INSTANCE = new DefaultKey();

    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern UUID =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private DefaultKey() {
    }

    @Override
    public String key(String method, URI uri) {
        StringBuilder key = new StringBuilder(method.toUpperCase(Locale.ROOT)).append(' ');
        String host = uri.getHost();
        if (host != null) {
            key.append(host.toLowerCase(Locale.ROOT));
            int port = uri.getPort();
            if (port != -1 && port != defaultPort(uri.getScheme())) {
                key.append(':').append(port);
            }
        }
        key.append(normalizePath(uri.getRawPath()));
        return key.toString();
    }

    private static int defaultPort(String scheme) {
        if (scheme == null) {
            return -1;
        }
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "http":
            case "ws":
                return 80;
            case "https":
            case "wss":
                return 443;
            default:
                return -1;
        }
    }

    private static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || rawPath.equals("/")) {
            return "/";
        }
        String path = rawPath.endsWith("/") ? rawPath.substring(0, rawPath.length() - 1) : rawPath;
        String[] segments = path.split("/", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                out.append('/');
            }
            String segment = segments[i];
            boolean id = DIGITS.matcher(segment).matches() || UUID.matcher(segment).matches();
            out.append(id ? "{id}" : segment);
        }
        String result = out.toString();
        return result.startsWith("/") ? result : "/" + result;
    }
}
