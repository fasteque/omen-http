package ch.fasteque.omen;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * When a rule branch fires, judged against the values of the rule's header. The set is fixed in this version; create
 * conditions with {@link Conditions}. A condition holds if it holds for at least one occurrence of the header. A value
 * a condition cannot parse never makes it hold, and never causes an exception.
 */
public sealed interface Condition
        permits Condition.Present, Condition.EqualTo, Condition.Matches, Condition.DateWithin,
        Condition.DateInPast, Condition.Below {

    /** Holds when the header occurs at least once, even with an empty value. */
    record Present() implements Condition {
    }

    /**
     * Holds when a value, with surrounding whitespace removed, equals {@code expected} exactly (case-sensitive).
     *
     * @param expected the expected value
     */
    record EqualTo(String expected) implements Condition {
        /** Rejects {@code null}. */
        public EqualTo {
            Objects.requireNonNull(expected, "expected");
        }
    }

    /** Holds when a value, with surrounding whitespace removed, fully matches a regular expression. */
    final class Matches implements Condition {
        private final Pattern pattern;

        Matches(String regex) {
            this.pattern = Pattern.compile(Objects.requireNonNull(regex, "regex"));
        }

        /**
         * Returns the compiled pattern.
         *
         * @return the pattern
         */
        public Pattern pattern() {
            return pattern;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Matches m && m.pattern.pattern().equals(pattern.pattern());
        }

        @Override
        public int hashCode() {
            return pattern.pattern().hashCode();
        }

        @Override
        public String toString() {
            return "Matches[" + pattern.pattern() + "]";
        }
    }

    /**
     * Holds when a value is a date that is not before now and not after now plus {@code window}.
     *
     * @param window the window; not negative
     */
    record DateWithin(Duration window) implements Condition {
        /** Rejects {@code null} and negative windows. */
        public DateWithin {
            Objects.requireNonNull(window, "window");
            if (window.isNegative()) {
                throw new IllegalArgumentException("window must not be negative: " + window);
            }
        }
    }

    /** Holds when a value is a date at or before now. */
    record DateInPast() implements Condition {
    }

    /**
     * Holds when a value is a base-10 integer strictly less than {@code limit}.
     *
     * @param limit the exclusive upper bound
     */
    record Below(long limit) implements Condition {
    }
}
