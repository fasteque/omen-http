package ch.fasteque.omen;

/**
 * Severity of a {@link Notice}. Each rule branch has exactly one level.
 *
 * <p>Omen uses its own enum instead of {@link System.Logger.Level} so that rule definitions do not depend on the
 * logging API; {@link #toLoggerLevel()} gives the platform-logger equivalent.
 */
public enum Level {
    /** Diagnostic detail, normally hidden. */
    DEBUG(System.Logger.Level.DEBUG),
    /** Informational, for example an announced but future deprecation. */
    INFO(System.Logger.Level.INFO),
    /** Something the client team should act on, for example a deprecated endpoint. */
    WARN(System.Logger.Level.WARNING),
    /** Urgent, for example an endpoint whose sunset is imminent or past. */
    ERROR(System.Logger.Level.ERROR);

    private final System.Logger.Level loggerLevel;

    Level(System.Logger.Level loggerLevel) {
        this.loggerLevel = loggerLevel;
    }

    /**
     * Returns the {@link System.Logger.Level} notices of this level are logged at.
     *
     * @return the platform logger level
     */
    public System.Logger.Level toLoggerLevel() {
        return loggerLevel;
    }

    /**
     * Tells whether this level is at least as severe as {@code other}.
     *
     * @param other the level to compare with
     * @return {@code true} if this level is the same as or more severe than {@code other}
     */
    public boolean isAtLeast(Level other) {
        return compareTo(other) >= 0;
    }
}
