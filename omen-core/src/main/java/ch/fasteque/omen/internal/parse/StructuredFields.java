package ch.fasteque.omen.internal.parse;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Parser for the subset of RFC 9651 structured fields Omen needs: Items and Lists of Items (no Inner Lists, no
 * Dictionaries), with Integer, Decimal, String, Token, Byte Sequence, Boolean and Date bare items and parameters.
 * Never throws on bad input; any syntax error makes the whole field invalid, as RFC 9651 requires.
 */
public final class StructuredFields {

    /**
     * A Token bare item, kept apart from {@link String} bare items.
     *
     * @param value the token text
     */
    public record Token(String value) {
    }

    /**
     * A Byte Sequence bare item, kept in its base64 form.
     *
     * @param base64 the base64 text between the colons
     */
    public record ByteSequence(String base64) {
    }

    /**
     * An Item: a bare item plus parameters in their original order.
     *
     * @param value      Long, Double, String, Token, ByteSequence, Boolean or Instant
     * @param parameters parameter values of the same types, keyed by parameter name
     */
    public record Item(Object value, Map<String, Object> parameters) {

        /**
         * Returns an integer parameter, if present and of Integer type.
         *
         * @param name the parameter name
         * @return the value, or empty if absent or not an Integer
         */
        public Optional<Long> integerParameter(String name) {
            return parameters.get(name) instanceof Long l ? Optional.of(l) : Optional.empty();
        }

        /**
         * Returns the bare item as text if it is a String or Token.
         *
         * @return the text, or empty for other bare item types
         */
        public Optional<String> textValue() {
            if (value instanceof String s) {
                return Optional.of(s);
            }
            if (value instanceof Token t) {
                return Optional.of(t.value());
            }
            return Optional.empty();
        }
    }

    private static final long MAX_INTEGER = 999_999_999_999_999L;

    private StructuredFields() {
    }

    /**
     * Parses a List field. Multiple field lines must be joined with {@code ", "} by the caller.
     *
     * @param value the field value, may be {@code null}
     * @return the items, or empty if the value is not a valid List of Items
     */
    public static Optional<List<Item>> parseList(String value) {
        if (value == null) {
            return Optional.empty();
        }
        Parser p = new Parser(value);
        try {
            p.skipSp();
            List<Item> items = new ArrayList<>();
            while (!p.atEnd()) {
                items.add(p.item());
                p.skipOws();
                if (p.atEnd()) {
                    break;
                }
                p.expect(',');
                p.skipOws();
                if (p.atEnd()) {
                    throw new SyntaxError(); // trailing comma
                }
            }
            return Optional.of(Collections.unmodifiableList(items));
        } catch (SyntaxError e) {
            return Optional.empty();
        }
    }

    /**
     * Parses an Item field.
     *
     * @param value the field value, may be {@code null}
     * @return the item, or empty if the value is not a valid Item
     */
    public static Optional<Item> parseItem(String value) {
        if (value == null) {
            return Optional.empty();
        }
        Parser p = new Parser(value);
        try {
            p.skipSp();
            Item item = p.item();
            p.skipSp();
            if (!p.atEnd()) {
                throw new SyntaxError();
            }
            return Optional.of(item);
        } catch (SyntaxError e) {
            return Optional.empty();
        }
    }

    /** Internal control flow for syntax errors; never escapes this class. */
    private static final class SyntaxError extends Exception {
        private static final long serialVersionUID = 1L;

        SyntaxError() {
            super(null, null, false, false);
        }
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        boolean atEnd() {
            return pos >= s.length();
        }

        char peek() {
            return s.charAt(pos);
        }

        void expect(char c) throws SyntaxError {
            if (atEnd() || peek() != c) {
                throw new SyntaxError();
            }
            pos++;
        }

        void skipSp() {
            while (!atEnd() && peek() == ' ') {
                pos++;
            }
        }

        void skipOws() {
            while (!atEnd() && (peek() == ' ' || peek() == '\t')) {
                pos++;
            }
        }

        Item item() throws SyntaxError {
            Object bare = bareItem();
            Map<String, Object> params = new LinkedHashMap<>();
            while (!atEnd() && peek() == ';') {
                pos++;
                skipSp();
                String key = key();
                Object paramValue = Boolean.TRUE;
                if (!atEnd() && peek() == '=') {
                    pos++;
                    paramValue = bareItem();
                }
                params.put(key, paramValue);
            }
            return new Item(bare, Collections.unmodifiableMap(params));
        }

        Object bareItem() throws SyntaxError {
            if (atEnd()) {
                throw new SyntaxError();
            }
            char c = peek();
            if (c == '-' || isDigit(c)) {
                return number();
            }
            if (c == '"') {
                return string();
            }
            if (c == '*' || isAlpha(c)) {
                return token();
            }
            if (c == ':') {
                return byteSequence();
            }
            if (c == '?') {
                return bool();
            }
            if (c == '@') {
                pos++;
                Object n = number();
                if (!(n instanceof Long seconds)) {
                    throw new SyntaxError();
                }
                return Instant.ofEpochSecond(seconds);
            }
            throw new SyntaxError();
        }

        Object number() throws SyntaxError {
            int start = pos;
            boolean negative = false;
            if (!atEnd() && peek() == '-') {
                negative = true;
                pos++;
            }
            int digitsStart = pos;
            while (!atEnd() && isDigit(peek())) {
                pos++;
            }
            int intDigits = pos - digitsStart;
            if (intDigits == 0) {
                throw new SyntaxError();
            }
            if (!atEnd() && peek() == '.') {
                if (intDigits > 12) {
                    throw new SyntaxError();
                }
                pos++;
                int fracStart = pos;
                while (!atEnd() && isDigit(peek())) {
                    pos++;
                }
                int fracDigits = pos - fracStart;
                if (fracDigits < 1 || fracDigits > 3) {
                    throw new SyntaxError();
                }
                return Double.parseDouble(s.substring(start, pos));
            }
            if (intDigits > 15) {
                throw new SyntaxError();
            }
            long v = Long.parseLong(s.substring(digitsStart, pos));
            if (v > MAX_INTEGER) {
                throw new SyntaxError();
            }
            return negative ? -v : v;
        }

        String string() throws SyntaxError {
            pos++; // opening quote
            StringBuilder out = new StringBuilder();
            while (!atEnd()) {
                char c = s.charAt(pos++);
                if (c == '\\') {
                    if (atEnd()) {
                        throw new SyntaxError();
                    }
                    char next = s.charAt(pos++);
                    if (next != '"' && next != '\\') {
                        throw new SyntaxError();
                    }
                    out.append(next);
                } else if (c == '"') {
                    return out.toString();
                } else if (c < 0x20 || c > 0x7e) {
                    throw new SyntaxError();
                } else {
                    out.append(c);
                }
            }
            throw new SyntaxError(); // unterminated
        }

        Token token() {
            int start = pos;
            pos++;
            while (!atEnd() && isTokenChar(peek())) {
                pos++;
            }
            return new Token(s.substring(start, pos));
        }

        ByteSequence byteSequence() throws SyntaxError {
            pos++;
            int start = pos;
            while (!atEnd() && peek() != ':') {
                char c = peek();
                if (!(isAlpha(c) || isDigit(c) || c == '+' || c == '/' || c == '=')) {
                    throw new SyntaxError();
                }
                pos++;
            }
            if (atEnd()) {
                throw new SyntaxError();
            }
            String base64 = s.substring(start, pos);
            pos++;
            return new ByteSequence(base64);
        }

        Boolean bool() throws SyntaxError {
            pos++;
            if (atEnd()) {
                throw new SyntaxError();
            }
            char c = s.charAt(pos++);
            if (c == '1') {
                return Boolean.TRUE;
            }
            if (c == '0') {
                return Boolean.FALSE;
            }
            throw new SyntaxError();
        }

        String key() throws SyntaxError {
            if (atEnd() || !(peek() == '*' || (peek() >= 'a' && peek() <= 'z'))) {
                throw new SyntaxError();
            }
            int start = pos;
            pos++;
            while (!atEnd()) {
                char c = peek();
                if ((c >= 'a' && c <= 'z') || isDigit(c) || c == '_' || c == '-' || c == '.' || c == '*') {
                    pos++;
                } else {
                    break;
                }
            }
            return s.substring(start, pos);
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static boolean isAlpha(char c) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
        }

        private static boolean isTokenChar(char c) {
            return isAlpha(c) || isDigit(c) || ":/!#$%&'*+-.^_`|~".indexOf(c) >= 0;
        }
    }
}
