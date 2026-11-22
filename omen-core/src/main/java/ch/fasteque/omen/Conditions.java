package ch.fasteque.omen;

import java.time.Duration;

/**
 * Factory for the v0.1 {@link Condition}s.
 *
 * <p>Dates are accepted as HTTP-dates ({@code Sun, 06 Nov 1994 08:49:37 GMT} and the obsolete RFC 850 and asctime
 * forms) or as RFC 9651 structured-field dates ({@code @1688169599}). There are no combinators: to express "A or B",
 * give a rule two branches with the same level.
 */
public final class Conditions {

    private static final Condition.Present PRESENT = new Condition.Present();
    private static final Condition.DateInPast DATE_IN_PAST = new Condition.DateInPast();

    private Conditions() {
    }

    /**
     * The header occurs at least once, even with an empty value.
     *
     * @return the condition
     */
    public static Condition present() {
        return PRESENT;
    }

    /**
     * A trimmed value equals {@code expected} exactly (case-sensitive).
     *
     * @param expected the expected value
     * @return the condition
     */
    public static Condition equalTo(String expected) {
        return new Condition.EqualTo(expected);
    }

    /**
     * A trimmed value fully matches {@code regex}.
     *
     * @param regex a {@link java.util.regex.Pattern} regular expression
     * @return the condition
     * @throws IllegalArgumentException if {@code regex} is not a valid pattern
     */
    public static Condition matches(String regex) {
        return new Condition.Matches(regex);
    }

    /**
     * A value is a date from now up to now plus {@code window}, both inclusive. Dates already passed do not count; use
     * {@link #dateInPast()} for those.
     *
     * @param window how far ahead to look; not negative
     * @return the condition
     * @throws IllegalArgumentException if {@code window} is negative
     */
    public static Condition dateWithin(Duration window) {
        return new Condition.DateWithin(window);
    }

    /**
     * A value is a date at or before now.
     *
     * @return the condition
     */
    public static Condition dateInPast() {
        return DATE_IN_PAST;
    }

    /**
     * A trimmed value is a base-10 integer strictly less than {@code limit}.
     *
     * @param limit the exclusive upper bound
     * @return the condition
     */
    public static Condition below(long limit) {
        return new Condition.Below(limit);
    }
}
