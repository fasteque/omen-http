package ch.fasteque.omen.internal.parse;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parser for the {@code Link} header (RFC 8288), reduced to what Omen needs: target URIs and their relation types.
 * Never throws; a link that cannot be parsed is skipped, and parsing of that field line stops there.
 */
public final class LinkHeader {

    /**
     * One link value.
     *
     * @param target the target URI, resolved against the request URI
     * @param rels   relation types, lower-cased
     */
    public record Link(URI target, Set<String> rels) {
    }

    private LinkHeader() {
    }

    /**
     * Parses all {@code Link} field lines of a response.
     *
     * @param values the field lines, may be {@code null}
     * @param base   the request URI that relative targets are resolved against, may be {@code null}
     * @return the links that could be parsed, in order
     */
    public static List<Link> parse(List<String> values, URI base) {
        if (values == null) {
            return List.of();
        }
        List<Link> links = new ArrayList<>();
        for (String value : values) {
            if (value != null) {
                parseLine(value, base, links);
            }
        }
        return Collections.unmodifiableList(links);
    }

    /**
     * Returns the target of the first link with the given relation type.
     *
     * @param links the parsed links
     * @param rel   the relation type, case-insensitive
     * @return the target, or {@code null} if none
     */
    public static URI firstTarget(List<Link> links, String rel) {
        String wanted = rel.toLowerCase(Locale.ROOT);
        for (Link link : links) {
            if (link.rels().contains(wanted)) {
                return link.target();
            }
        }
        return null;
    }

    private static void parseLine(String s, URI base, List<Link> out) {
        int pos = 0;
        int n = s.length();
        while (pos < n) {
            while (pos < n && (s.charAt(pos) == ' ' || s.charAt(pos) == '\t' || s.charAt(pos) == ',')) {
                pos++;
            }
            if (pos >= n) {
                return;
            }
            if (s.charAt(pos) != '<') {
                return;
            }
            int close = s.indexOf('>', pos + 1);
            if (close < 0) {
                return; // unterminated target
            }
            String target = s.substring(pos + 1, close).strip();
            pos = close + 1;
            Set<String> rels = new LinkedHashSet<>();
            // parameters up to the next top-level comma
            while (pos < n) {
                pos = skipWs(s, pos);
                if (pos >= n || s.charAt(pos) == ',') {
                    break;
                }
                if (s.charAt(pos) != ';') {
                    return; // garbage after target
                }
                pos = skipWs(s, pos + 1);
                int nameStart = pos;
                while (pos < n && isTokenChar(s.charAt(pos))) {
                    pos++;
                }
                String name = s.substring(nameStart, pos).toLowerCase(Locale.ROOT);
                pos = skipWs(s, pos);
                String paramValue = null;
                if (pos < n && s.charAt(pos) == '=') {
                    pos = skipWs(s, pos + 1);
                    if (pos < n && s.charAt(pos) == '"') {
                        StringBuilder sb = new StringBuilder();
                        pos++;
                        boolean closed = false;
                        while (pos < n) {
                            char c = s.charAt(pos++);
                            if (c == '\\' && pos < n) {
                                sb.append(s.charAt(pos++));
                            } else if (c == '"') {
                                closed = true;
                                break;
                            } else {
                                sb.append(c);
                            }
                        }
                        if (!closed) {
                            return; // unterminated quoted string
                        }
                        paramValue = sb.toString();
                    } else {
                        int valueStart = pos;
                        while (pos < n && isTokenChar(s.charAt(pos))) {
                            pos++;
                        }
                        paramValue = s.substring(valueStart, pos);
                    }
                }
                // RFC 8288: only the first occurrence of "rel" counts
                if (name.equals("rel") && rels.isEmpty() && paramValue != null) {
                    for (String rel : paramValue.strip().split("[ \\t]+")) {
                        if (!rel.isEmpty()) {
                            rels.add(rel.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            URI resolved = resolve(target, base);
            if (resolved != null && !rels.isEmpty()) { // a link without a relation type carries nothing for Omen
                out.add(new Link(resolved, Collections.unmodifiableSet(rels)));
            }
        }
    }

    private static URI resolve(String target, URI base) {
        try {
            URI uri = new URI(target);
            return base == null ? uri : base.resolve(uri);
        } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    private static int skipWs(String s, int pos) {
        while (pos < s.length() && (s.charAt(pos) == ' ' || s.charAt(pos) == '\t')) {
            pos++;
        }
        return pos;
    }

    private static boolean isTokenChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
    }
}
