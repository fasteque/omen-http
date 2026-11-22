package ch.fasteque.omen;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.internal.log.LogSink;
import org.junit.jupiter.api.Test;

class LevelTest {

    @Test
    void mapsToPlatformLoggerLevels() {
        assertThat(Level.DEBUG.toLoggerLevel()).isEqualTo(System.Logger.Level.DEBUG);
        assertThat(Level.INFO.toLoggerLevel()).isEqualTo(System.Logger.Level.INFO);
        assertThat(Level.WARN.toLoggerLevel()).isEqualTo(System.Logger.Level.WARNING);
        assertThat(Level.ERROR.toLoggerLevel()).isEqualTo(System.Logger.Level.ERROR);
    }

    @Test
    void orderingBySeverity() {
        assertThat(Level.ERROR.isAtLeast(Level.WARN)).isTrue();
        assertThat(Level.WARN.isAtLeast(Level.WARN)).isTrue();
        assertThat(Level.INFO.isAtLeast(Level.WARN)).isFalse();
    }

    @Test
    void defaultSinkTargetsOmenPlatformLogger() {
        assertThat(LogSink.LOGGER_NAME).isEqualTo("ch.fasteque.omen");
        assertThat(System.getLogger(LogSink.LOGGER_NAME).getName()).isEqualTo("ch.fasteque.omen");
        // Writing through the platform sink must not fail, with or without a cause.
        LogSink.platform().log(System.Logger.Level.DEBUG, "omen test record", null);
        LogSink.platform().log(System.Logger.Level.DEBUG, "omen test record", new RuntimeException("x"));
    }
}
