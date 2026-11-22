package ch.fasteque.omen;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Thrown by {@link Omen#evaluate(ResponseInfo)} in strict mode when a response produced notices at or above the
 * strict-mode minimum level. Meant for integration tests and CI: it turns an ignored header into a failing test.
 */
public final class OmenStrictModeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient List<Notice> notices;

    /**
     * Creates the exception.
     *
     * @param notices the notices that failed, in rule order; not empty
     */
    public OmenStrictModeException(List<Notice> notices) {
        super(describe(notices));
        this.notices = List.copyOf(notices);
    }

    /**
     * Returns the notices that made the response fail.
     *
     * @return the notices, in rule order
     */
    public List<Notice> notices() {
        return notices;
    }

    private static String describe(List<Notice> notices) {
        return "Omen strict mode: " + notices.size() + " notice(s): " + notices.stream()
                .map(n -> "[" + n.ruleId() + " " + n.level() + "] " + n.message())
                .collect(Collectors.joining("; "));
    }
}
