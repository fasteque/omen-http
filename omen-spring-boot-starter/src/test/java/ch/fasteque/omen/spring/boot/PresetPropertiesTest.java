package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.OmenStrictModeException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

/** spring-boot-starter spec: presets configured from properties, strict mode and logging from properties. */
class PresetPropertiesTest {

    private static String httpDateInDays(int days) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plusDays(days));
    }

    @Test
    void deprecationPresetOff() {
        starterOnly().withPropertyValues("omen.deprecation.enabled=false")
                .run(context -> assertThat(evaluate(context, "Deprecation", "@1688169599")).isEmpty());
    }

    @Test
    void sunsetWindow() {
        String sunset = httpDateInDays(60);
        starterOnly().withPropertyValues("omen.deprecation.sunset-within=90d")
                .run(context -> assertThat(evaluate(context, "Sunset", sunset)).extracting(Notice::level)
                        .containsExactly(Level.ERROR));
        // Control: with the default 30-day window the same sunset is not yet an ERROR.
        starterOnly().run(context -> assertThat(evaluate(context, "Sunset", sunset)).extracting(Notice::level)
                .doesNotContain(Level.ERROR));
    }

    @Test
    void sunsetOnceOff() {
        String sunset = httpDateInDays(5);
        starterOnly().withPropertyValues("omen.deprecation.sunset-once=false").run(context -> {
            assertThat(evaluate(context, "Sunset", sunset)).extracting(Notice::level).containsExactly(Level.ERROR);
            assertThat(evaluate(context, "Sunset", sunset)).extracting(Notice::level).containsExactly(Level.ERROR);
        });
    }

    @Test
    void rateLimitPresetOptIn() {
        starterOnly().withPropertyValues("omen.rate-limit.enabled=true")
                .run(context -> assertThat(evaluate(context, "RateLimit-Remaining", "3")).singleElement()
                        .satisfies(n -> {
                            assertThat(n.ruleId()).isEqualTo("rate-limit");
                            assertThat(n.level()).isEqualTo(Level.WARN);
                        }));
    }

    @Test
    void rateLimitThresholdAndLevel() {
        starterOnly().withPropertyValues("omen.rate-limit.enabled=true", "omen.rate-limit.below=50",
                "omen.rate-limit.level=info").run(context -> {
                    assertThat(evaluate(context, "RateLimit-Remaining", "40")).extracting(Notice::level)
                            .containsExactly(Level.INFO);
                    assertThat(evaluate(context, "RateLimit-Remaining", "60")).isEmpty();
                });
    }

    @Test
    void rateLimitOnce() {
        starterOnly().withPropertyValues("omen.rate-limit.enabled=true", "omen.rate-limit.once=true").run(context -> {
            assertThat(evaluate(context, "RateLimit-Remaining", "3")).hasSize(1);
            assertThat(evaluate(context, "RateLimit-Remaining", "3")).isEmpty();
        });
    }

    @Test
    void rateLimitAlwaysByDefaultWhenEnabled() {
        starterOnly().withPropertyValues("omen.rate-limit.enabled=true").run(context -> {
            assertThat(evaluate(context, "RateLimit-Remaining", "3")).hasSize(1);
            assertThat(evaluate(context, "RateLimit-Remaining", "3")).hasSize(1);
        });
    }

    @Test
    void strictModeOn() {
        starterOnly().withPropertyValues("omen.strict.enabled=true")
                .run(context -> assertThatThrownBy(() -> evaluate(context, "Deprecation", "@1688169599"))
                        .isInstanceOf(OmenStrictModeException.class));
    }

    @Test
    void minimumLevel() {
        starterOnly().withPropertyValues("omen.strict.enabled=true", "omen.strict.minimum-level=error")
                .run(context -> assertThat(evaluate(context, "Deprecation", "@1688169599"))
                        .extracting(Notice::level).containsExactly(Level.WARN));
    }

    @Test
    void loggingOff() {
        List<Notice> received = new CopyOnWriteArrayList<>();
        NoticeListener listener = received::add;
        // Control: logging on by default reaches the JUL handler, so an empty capture below means "not logged".
        assertThat(logged(() -> starterOnly().withBean(NoticeListener.class, () -> listener)
                .run(context -> evaluate(context, "Deprecation", "@1688169599")))).isNotEmpty();
        received.clear();

        List<LogRecord> records = logged(() -> starterOnly().withPropertyValues("omen.logging=false")
                .withBean(NoticeListener.class, () -> listener)
                .run(context -> evaluate(context, "Deprecation", "@1688169599")));

        assertThat(records).isEmpty();
        assertThat(received).hasSize(1);
    }

    private static List<LogRecord> logged(Runnable action) {
        Logger logger = Logger.getLogger("ch.fasteque.omen");
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            action.run();
        } finally {
            logger.removeHandler(handler);
        }
        return records;
    }
}
