package ch.fasteque.omen.okhttp;

import ch.fasteque.omen.Notice;
import ch.fasteque.omen.OmenStrictModeException;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Thrown by {@link OmenInterceptor} when Omen is in strict mode and a response produced notices at or above the
 * strict-mode minimum level.
 *
 * <p>It is an {@link IOException}, so OkHttp treats it like any other I/O failure of the call:
 * {@code Call.execute()} throws it, an enqueued call delivers it to {@code Callback.onFailure} (and never to
 * {@code onResponse}), and Retrofit or generated clients report it through their usual failure path. The response
 * has already been closed when this exception is thrown.
 *
 * <p>The cause is always the {@link OmenStrictModeException} thrown by {@code Omen.evaluate}.
 */
public final class OmenStrictModeIOException extends IOException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param cause the strict-mode exception thrown by Omen; its message is reused
     * @throws NullPointerException if {@code cause} is {@code null}
     */
    public OmenStrictModeIOException(OmenStrictModeException cause) {
        super(Objects.requireNonNull(cause, "cause").getMessage(), cause);
    }

    /**
     * Returns the notices that made the response fail.
     *
     * @return the notices, in rule order; empty only if they are no longer available, for example after Java
     *     serialization
     */
    public List<Notice> notices() {
        if (getCause() instanceof OmenStrictModeException strict && strict.notices() != null) {
            return strict.notices();
        }
        return List.of();
    }
}
