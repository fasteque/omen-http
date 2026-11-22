package ch.fasteque.omen.internal.eval;

import ch.fasteque.omen.internal.parse.HttpDates;
import ch.fasteque.omen.internal.parse.StructuredFields;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;

/** Parsing of single header values shared by conditions and presets. */
public final class Values {

    private Values() {
    }

    /**
     * Parses an HTTP-date or an RFC 9651 structured-field date ({@code @} epoch seconds).
     *
     * @param value the value
     * @param now   the evaluation instant
     * @return the date, or empty if malformed
     */
    public static Optional<Instant> date(String value, Instant now) {
        Optional<Instant> httpDate = HttpDates.parse(value, now);
        if (httpDate.isPresent()) {
            return httpDate;
        }
        if (value != null && value.strip().startsWith("@")) {
            return StructuredFields.parseItem(value)
                    .filter(item -> item.value() instanceof Instant)
                    .map(item -> (Instant) item.value());
        }
        return Optional.empty();
    }

    /**
     * Parses a trimmed base-10 integer.
     *
     * @param value the value
     * @return the number, or empty if malformed or out of range
     */
    public static OptionalLong integer(String value) {
        if (value == null) {
            return OptionalLong.empty();
        }
        String v = value.strip();
        if (v.isEmpty() || v.length() > 19) {
            return OptionalLong.empty();
        }
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (!(c >= '0' && c <= '9') && !(i == 0 && c == '-' && v.length() > 1)) {
                return OptionalLong.empty();
            }
        }
        try {
            return OptionalLong.of(Long.parseLong(v));
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }
}
