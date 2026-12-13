package ch.fasteque.omen;

/**
 * Receives every rule match, including the repeats that a {@code once} branch keeps out of the logs, notice listeners
 * and the result of {@link Omen#evaluate(ResponseInfo)}. Use it to count how often something happens, for example in
 * metrics; use a {@link NoticeListener} to react to notices.
 *
 * <p>Match listeners are registered with {@link Omen.Builder#matchListener(MatchListener)}. They run synchronously on
 * the thread that called {@code evaluate}, in registration order, before the {@code once} check, logging and notice
 * listeners, and in strict mode too, so keep them fast. An exception thrown by a match listener is caught and logged;
 * it never reaches the caller and does not stop other listeners or change which notices are emitted.
 */
@FunctionalInterface
public interface MatchListener {

    /**
     * Called once for every rule that matches a response.
     *
     * @param notice the notice the match produces; for a repeat that {@code once} suppresses, the notice that would
     *               have been emitted
     */
    void onMatch(Notice notice);
}
