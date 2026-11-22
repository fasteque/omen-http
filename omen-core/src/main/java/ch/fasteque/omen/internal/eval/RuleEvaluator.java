package ch.fasteque.omen.internal.eval;

import java.util.Optional;

/** Decides whether, and how, a rule matches a response. Implementations must be thread-safe. */
@FunctionalInterface
public interface RuleEvaluator {

    /**
     * Evaluates the rule.
     *
     * @param context the response and evaluation services
     * @return the first matching branch, or empty
     */
    Optional<Match> evaluate(EvalContext context);
}
