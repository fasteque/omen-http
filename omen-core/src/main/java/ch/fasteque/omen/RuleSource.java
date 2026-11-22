package ch.fasteque.omen;

/**
 * Anything that yields a {@link Rule}: a rule, an unfinished rule builder, or a preset. Lets builders and presets be
 * passed to {@link Omen.Builder#rule(RuleSource)} without an explicit build step.
 */
@FunctionalInterface
public interface RuleSource {

    /**
     * Returns the rule; builders return a new immutable snapshot on every call.
     *
     * @return the rule
     */
    Rule toRule();
}
