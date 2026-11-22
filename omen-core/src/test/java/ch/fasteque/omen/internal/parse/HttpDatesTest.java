package ch.fasteque.omen.internal.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class HttpDatesTest {

    private static final Instant NOW = Instant.parse("2026-11-22T00:00:00Z");
    private static final Instant RFC_EXAMPLE = Instant.parse("1994-11-06T08:49:37Z");

    @Test
    void parsesImfFixdate() {
        assertThat(HttpDates.parse("Sun, 06 Nov 1994 08:49:37 GMT", NOW)).contains(RFC_EXAMPLE);
    }

    @Test
    void parsesRfc850() {
        assertThat(HttpDates.parse("Sunday, 06-Nov-94 08:49:37 GMT", NOW)).contains(RFC_EXAMPLE);
    }

    @Test
    void parsesAsctime() {
        assertThat(HttpDates.parse("Sun Nov  6 08:49:37 1994", NOW)).contains(RFC_EXAMPLE);
    }

    @Test
    void rfc850TwoDigitYearNotMoreThanFiftyYearsAhead() {
        // 2026 + 50 = 2076: "76" stays in this century, "77" goes back to 1977.
        assertThat(HttpDates.parse("Wednesday, 01-Jan-76 00:00:00 GMT", NOW))
                .contains(Instant.parse("2076-01-01T00:00:00Z"));
        assertThat(HttpDates.parse("Saturday, 01-Jan-77 00:00:00 GMT", NOW))
                .contains(Instant.parse("1977-01-01T00:00:00Z"));
    }

    @Test
    void parsesSunsetExampleAndTrimsWhitespace() {
        assertThat(HttpDates.parse("  Sat, 31 Dec 2050 23:59:59 GMT ", NOW))
                .contains(Instant.parse("2050-12-31T23:59:59Z"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "",
        "   ",
        "next tuesday",
        "@1688169599",
        "Sun, 06 Nov 1994 08:49:37 UTC",   // bad zone
        "Sun, 06 Nov 1994 08:49:37 +0000", // bad zone
        "Mon, 06 Nov 1994 08:49:37 GMT",   // wrong weekday
        "Sun, 06 Foo 1994 08:49:37 GMT",   // wrong month
        "Xyz, 06 Nov 1994 08:49:37 GMT",   // unknown weekday
        "Sun, 32 Nov 1994 08:49:37 GMT",   // day out of range
        "Sun, 06 Nov 1994 24:00:00 GMT",   // hour out of range
        "Sun, 06 Nov 1994 08:60:00 GMT",   // minute out of range
        "Sun, 06 Nov 1994 08:49:60 GMT",   // leap second not representable
        "Sun, 6 Nov 1994 08:49:37 GMT",    // single-digit day
        "sun, 06 nov 1994 08:49:37 gmt",   // case-sensitive grammar
        "Sun, 06 Nov 1994 08:49:37 GMT trailing",
        "Sun Nov 6 08:49:37 1994",         // asctime needs two-character day
        "Sunday, 06-Nov-1994 08:49:37 GMT"
    })
    void malformedValuesAreEmptyAndNeverThrow(String value) {
        assertThat(HttpDates.parse(value, NOW)).isEmpty();
    }
}
