package ch.fasteque.omen.internal.log;

/** Where Omen writes log records. The default goes to the platform logger {@code ch.fasteque.omen}. */
public interface LogSink {

    /** Name of the platform logger Omen writes to. */
    String LOGGER_NAME = "ch.fasteque.omen";

    /**
     * Writes a record.
     *
     * @param level   the level
     * @param message the message
     * @param thrown  an optional cause, may be {@code null}
     */
    void log(System.Logger.Level level, String message, Throwable thrown);

    /**
     * Returns the sink that writes to {@code System.getLogger("ch.fasteque.omen")}.
     *
     * @return the platform sink
     */
    static LogSink platform() {
        System.Logger logger = System.getLogger(LOGGER_NAME);
        return (level, message, thrown) -> {
            if (thrown == null) {
                logger.log(level, message);
            } else {
                logger.log(level, message, thrown);
            }
        };
    }
}
