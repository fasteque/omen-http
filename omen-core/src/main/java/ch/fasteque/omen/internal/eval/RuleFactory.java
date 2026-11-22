package ch.fasteque.omen.internal.eval;

import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Rule;
import java.util.List;

/**
 * Creates rules with a custom evaluator, for presets. {@link Rule} registers the implementation in its static
 * initializer (the "shared secrets" pattern), so the public API never mentions internal types.
 */
public interface RuleFactory {

    /**
     * Creates a rule.
     *
     * @param id        the rule identifier
     * @param evaluator the evaluator
     * @param listeners rule listeners
     * @return the rule
     */
    Rule create(String id, RuleEvaluator evaluator, List<NoticeListener> listeners);

    /**
     * Returns the registered factory.
     *
     * @return the factory
     */
    static RuleFactory instance() {
        return Holder.get();
    }

    /**
     * Registers the factory; called once by {@link Rule}.
     *
     * @param factory the factory
     */
    static void register(RuleFactory factory) {
        Holder.factory = factory;
    }

    /** Holds the registered factory. */
    final class Holder {
        private static volatile RuleFactory factory;

        private Holder() {
        }

        static RuleFactory get() {
            RuleFactory f = factory;
            if (f == null) {
                try {
                    Class.forName(Rule.class.getName(), true, Rule.class.getClassLoader());
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException(e);
                }
                f = factory;
            }
            return f;
        }
    }
}
