package ch.fasteque.omen.internal.eval;

import ch.fasteque.omen.Condition;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** Evaluates {@link Condition}s against header values. */
public final class ConditionEvaluator {

    private ConditionEvaluator() {
    }

    /**
     * Tells whether a condition holds for at least one value. Values the condition cannot parse are reported.
     *
     * @param condition the condition
     * @param header    the header name, for reporting
     * @param values    the header's values; empty if absent
     * @param context   the evaluation context
     * @return whether the condition holds
     */
    public static boolean holds(Condition condition, String header, List<String> values, EvalContext context) {
        if (values.isEmpty()) {
            return false;
        }
        if (condition instanceof Condition.Present) {
            return true;
        }
        boolean holds = false;
        for (String value : values) {
            Optional<Boolean> result = holdsFor(condition, value, context.now());
            if (result.isEmpty()) {
                context.reportMalformed(header, value);
            } else if (result.get()) {
                holds = true;
            }
        }
        return holds;
    }

    /** Empty means the value is malformed for this condition. */
    private static Optional<Boolean> holdsFor(Condition condition, String value, Instant now) {
        if (condition instanceof Condition.EqualTo eq) {
            return Optional.of(value.strip().equals(eq.expected()));
        }
        if (condition instanceof Condition.Matches m) {
            return Optional.of(m.pattern().matcher(value.strip()).matches());
        }
        if (condition instanceof Condition.DateWithin within) {
            return Values.date(value, now)
                    .map(date -> !date.isBefore(now) && !date.isAfter(now.plus(within.window())));
        }
        if (condition instanceof Condition.DateInPast) {
            return Values.date(value, now).map(date -> !date.isAfter(now));
        }
        if (condition instanceof Condition.Below below) {
            OptionalLong n = Values.integer(value);
            return n.isPresent() ? Optional.of(n.getAsLong() < below.limit()) : Optional.empty();
        }
        throw new IllegalStateException("Unknown condition " + condition);
    }

    /**
     * Describes a condition for notice messages.
     *
     * @param condition the condition
     * @return a short description, for example {@code "is present"}
     */
    public static String describe(Condition condition) {
        if (condition instanceof Condition.Present) {
            return "is present";
        }
        if (condition instanceof Condition.EqualTo eq) {
            return "equals \"" + eq.expected() + "\"";
        }
        if (condition instanceof Condition.Matches m) {
            return "matches /" + m.pattern().pattern() + "/";
        }
        if (condition instanceof Condition.DateWithin within) {
            return "is a date within " + within.window();
        }
        if (condition instanceof Condition.DateInPast) {
            return "is a date in the past";
        }
        if (condition instanceof Condition.Below below) {
            return "is below " + below.limit();
        }
        return condition.toString();
    }
}
