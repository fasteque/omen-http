package ch.fasteque.omen;

import ch.fasteque.omen.internal.eval.ConditionEvaluator;
import ch.fasteque.omen.internal.eval.Match;
import ch.fasteque.omen.internal.eval.RuleEvaluator;
import ch.fasteque.omen.internal.eval.RuleFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * An immutable rule: which header to watch, an ordered list of branches (condition, level, once or always), and
 * optional listeners.
 *
 * <p>Build one with {@link #header(String)}:
 * <pre>{@code
 * Rule.header("Sunset")
 *     .whenDateWithin(Duration.ofDays(30)).log(Level.ERROR)
 *     .whenDateInPast().log(Level.ERROR)
 *     .whenPresent().log(Level.WARN).always()
 * }</pre>
 *
 * <p>Branches are tried in order and the first whose condition holds produces the rule's only notice for that
 * response, so put the most severe branch first. "A or B" is written as two branches with the same level. A branch is
 * {@code once} unless {@link Branches#always()} is called: it then fires only the first time per endpoint (see
 * {@link EndpointKeyFunction}) and level in an {@link Omen} instance.
 */
public final class Rule implements RuleSource {

    static {
        RuleFactory.register(Rule::new);
    }

    private final String id;
    private final RuleEvaluator evaluator;
    private final List<NoticeListener> listeners;

    private Rule(String id, RuleEvaluator evaluator, List<NoticeListener> listeners) {
        this.id = requireId(id);
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.listeners = List.copyOf(listeners);
    }

    /**
     * Starts a rule on a response header. The rule identifier defaults to the lower-cased header name.
     *
     * @param name the header name, matched case-insensitively
     * @return the builder
     * @throws IllegalArgumentException if {@code name} is blank
     */
    public static Builder header(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("header name must not be blank");
        }
        return new Builder(new Draft(name.strip()));
    }

    /**
     * Returns the rule identifier, unique within an {@link Omen} instance and carried by its notices.
     *
     * @return the identifier
     */
    public String id() {
        return id;
    }

    /** Returns this rule. */
    @Override
    public Rule toRule() {
        return this;
    }

    @Override
    public String toString() {
        return "Rule[" + id + "]";
    }

    RuleEvaluator evaluator() {
        return evaluator;
    }

    List<NoticeListener> listeners() {
        return listeners;
    }

    private static String requireId(String id) {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("rule id must not be blank");
        }
        return id;
    }

    /** Shared mutable state behind the builder stages. */
    private static final class Draft {
        final String header;
        String id;
        final List<Branch> branches = new ArrayList<>();
        final List<NoticeListener> listeners = new ArrayList<>();
        Condition pending;

        Draft(String header) {
            this.header = header;
            this.id = header.toLowerCase(Locale.ROOT);
        }

        Rule build() {
            if (branches.isEmpty()) {
                throw new IllegalStateException("rule " + id + " has no branch");
            }
            return new Rule(id, new HeaderRuleEvaluator(header, List.copyOf(branches)), listeners);
        }
    }

    private record Branch(Condition condition, Level level, boolean once) {
    }

    private static final class HeaderRuleEvaluator implements RuleEvaluator {
        private final String header;
        private final List<Branch> branches;

        HeaderRuleEvaluator(String header, List<Branch> branches) {
            this.header = header;
            this.branches = branches;
        }

        @Override
        public Optional<Match> evaluate(ch.fasteque.omen.internal.eval.EvalContext context) {
            List<String> values = context.values(header);
            if (values.isEmpty()) {
                return Optional.empty();
            }
            for (Branch branch : branches) {
                if (ConditionEvaluator.holds(branch.condition(), header, values, context)) {
                    String message = header + " " + ConditionEvaluator.describe(branch.condition())
                            + " (value: " + String.join(" | ", values) + ")";
                    return Optional.of(new Match(branch.level(), branch.once(), header, values, message, Map.of()));
                }
            }
            return Optional.empty();
        }
    }

    /**
     * Common branch-starting methods of {@link Builder} and {@link Branches}. Each starts a branch, which
     * {@link LevelStage#log(Level)} completes.
     */
    public abstract static sealed class When permits Builder, Branches {
        final Draft draft;

        When(Draft draft) {
            this.draft = draft;
        }

        /**
         * Starts a branch with any condition.
         *
         * @param condition the condition, see {@link Conditions}
         * @return the stage that sets the branch level
         */
        public LevelStage when(Condition condition) {
            draft.pending = Objects.requireNonNull(condition, "condition");
            return new LevelStage(draft);
        }

        /**
         * Starts a branch on {@link Conditions#present()}.
         *
         * @return the stage that sets the branch level
         */
        public LevelStage whenPresent() {
            return when(Conditions.present());
        }

        /**
         * Starts a branch on {@link Conditions#equalTo(String)}.
         *
         * @param expected the expected value
         * @return the stage that sets the branch level
         */
        public LevelStage whenEquals(String expected) {
            return when(Conditions.equalTo(expected));
        }

        /**
         * Starts a branch on {@link Conditions#matches(String)}.
         *
         * @param regex the regular expression
         * @return the stage that sets the branch level
         * @throws IllegalArgumentException if {@code regex} is not a valid pattern
         */
        public LevelStage whenMatches(String regex) {
            return when(Conditions.matches(regex));
        }

        /**
         * Starts a branch on {@link Conditions#dateWithin(Duration)}.
         *
         * @param window how far ahead to look
         * @return the stage that sets the branch level
         */
        public LevelStage whenDateWithin(Duration window) {
            return when(Conditions.dateWithin(window));
        }

        /**
         * Starts a branch on {@link Conditions#dateInPast()}.
         *
         * @return the stage that sets the branch level
         */
        public LevelStage whenDateInPast() {
            return when(Conditions.dateInPast());
        }

        /**
         * Starts a branch on {@link Conditions#below(long)}.
         *
         * @param limit the exclusive upper bound
         * @return the stage that sets the branch level
         */
        public LevelStage whenBelow(long limit) {
            return when(Conditions.below(limit));
        }
    }

    /** First stage: optionally set the identifier, then start the first branch. */
    public static final class Builder extends When {

        Builder(Draft draft) {
            super(draft);
        }

        /**
         * Sets the rule identifier; defaults to the lower-cased header name.
         *
         * @param id the identifier, not blank
         * @return this builder
         */
        public Builder id(String id) {
            draft.id = requireId(id);
            return this;
        }
    }

    /** Sets the level of the branch just started. */
    public static final class LevelStage {
        private final Draft draft;

        LevelStage(Draft draft) {
            this.draft = draft;
        }

        /**
         * Completes the branch: when its condition holds, the rule emits a notice at {@code level}, logged at that
         * level. The branch is {@code once} until {@link Branches#always()} says otherwise.
         *
         * @param level the level
         * @return the rule so far, usable as a {@link RuleSource}
         */
        public Branches log(Level level) {
            Objects.requireNonNull(level, "level");
            draft.branches.add(new Branch(draft.pending, level, true));
            draft.pending = null;
            return new Branches(draft);
        }
    }

    /** A rule with at least one branch: adjust the last branch, add branches or listeners, or use it as is. */
    public static final class Branches extends When implements RuleSource {

        Branches(Draft draft) {
            super(draft);
        }

        /**
         * Makes the last branch fire only the first time per endpoint and level (the default).
         *
         * @return this stage
         */
        public Branches once() {
            return frequency(true);
        }

        /**
         * Makes the last branch fire on every matching response.
         *
         * @return this stage
         */
        public Branches always() {
            return frequency(false);
        }

        /**
         * Adds a listener that receives only this rule's notices, after the instance listeners.
         *
         * @param listener the listener
         * @return this stage
         */
        public Branches listener(NoticeListener listener) {
            draft.listeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * Builds the rule.
         *
         * @return a new immutable rule
         */
        public Rule build() {
            return draft.build();
        }

        /** Builds the rule, see {@link #build()}. */
        @Override
        public Rule toRule() {
            return build();
        }

        private Branches frequency(boolean once) {
            int last = draft.branches.size() - 1;
            Branch b = draft.branches.get(last);
            draft.branches.set(last, new Branch(b.condition(), b.level(), once));
            return this;
        }
    }
}
