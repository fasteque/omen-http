package ch.fasteque.omen;

/**
 * Receives notices as they are emitted. Listeners run synchronously on the thread that called
 * {@link Omen#evaluate(ResponseInfo)}, after the notice is logged. An exception thrown by a listener is caught and
 * logged; it never reaches the caller and does not stop other listeners.
 */
@FunctionalInterface
public interface NoticeListener {

    /**
     * Called once for every emitted notice.
     *
     * @param notice the notice
     */
    void onNotice(Notice notice);
}
