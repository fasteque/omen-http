package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.CLOCK;
import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Scenarios of the header-rules spec for each condition, evaluated through a real Omen instance. */
class ConditionsTest {

    private static boolean holds(Condition condition, String header, String... values) {
        return holds(CLOCK, condition, header, values);
    }

    private static boolean holds(Clock clock, Condition condition, String header, String... values) {
        String[] headers = new String[values.length * 2];
        for (int i = 0; i < values.length; i++) {
            headers[2 * i] = header;
            headers[2 * i + 1] = values[i];
        }
        Omen omen = Omen.builder().clock(clock).logging(false)
                .rule(Rule.header(header).when(condition).log(Level.WARN).always())
                .build();
        return !omen.evaluate(get("https://api.example.com/v1", headers)).isEmpty();
    }

    @Test
    void headerNameMatchingIsCaseInsensitive() {
        Omen omen = Omen.builder().logging(false).rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .build();
        assertThat(omen.evaluate(get("https://e.com/", "x-api-warn", "soon"))).hasSize(1);
        Omen lower = Omen.builder().logging(false).rule(Rule.header("x-api-warn").whenPresent().log(Level.WARN))
                .build();
        assertThat(lower.evaluate(get("https://e.com/", "X-API-WARN", "soon"))).hasSize(1);
    }

    @Test
    void presentHoldsForEmptyValueAndNotForAbsentHeader() {
        assertThat(holds(Conditions.present(), "X-Api-Warn", "")).isTrue();
        assertThat(holds(Conditions.present(), "X-Api-Warn")).isFalse();
    }

    @Test
    void equalsIsTrimmedAndCaseSensitive() {
        assertThat(holds(Conditions.equalTo("true"), "X-Flag", "  true ")).isTrue();
        assertThat(holds(Conditions.equalTo("true"), "X-Flag", "TRUE")).isFalse();
    }

    @Test
    void anyOccurrenceCanMatch() {
        assertThat(holds(Conditions.equalTo("on"), "X-Flag", "off", "on")).isTrue();
        assertThat(holds(Conditions.equalTo("on"), "X-Flag", "off", "off")).isFalse();
    }

    @Test
    void valuesAreNotSplitOnCommas() {
        assertThat(holds(Conditions.equalTo("on"), "X-Flag", "off, on")).isFalse();
        // The comma inside an HTTP-date is part of one value.
        Clock in2050 = Clock.fixed(Instant.parse("2050-12-15T00:00:00Z"), ZoneOffset.UTC);
        assertThat(holds(in2050, Conditions.dateWithin(Duration.ofDays(30)), "Sunset",
                "Sat, 31 Dec 2050 23:59:59 GMT")).isTrue();
    }

    @Test
    void regexMustMatchWholeTrimmedValue() {
        assertThat(holds(Conditions.matches("v[0-9]+"), "X-Version", "v2-beta")).isFalse();
        assertThat(holds(Conditions.matches("v[0-9]+"), "X-Version", " v2 ")).isTrue();
    }

    @Test
    void invalidRegexIsRejectedWhenTheRuleIsBuilt() {
        assertThatThrownBy(() -> Rule.header("X-Version").whenMatches("v[0-9"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Conditions.matches("v[0-9")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dateWithinWindow() {
        Condition within30 = Conditions.dateWithin(Duration.ofDays(30));
        assertThat(holds(within30, "Sunset", "Mon, 14 Dec 2026 00:00:00 GMT")).isTrue();
        assertThat(holds(within30, "Sunset", "Sun, 22 Nov 2026 00:00:00 GMT")).isTrue(); // now, inclusive
        assertThat(holds(within30, "Sunset", "Tue, 22 Dec 2026 00:00:00 GMT")).isTrue(); // now + 30d, inclusive
        assertThat(holds(within30, "Sunset", "Wed, 23 Dec 2026 00:00:00 GMT")).isFalse();
    }

    @Test
    void alreadyPassedIsNotWithinButInThePast() {
        assertThat(holds(Conditions.dateWithin(Duration.ofDays(30)), "Sunset", "Sun, 01 Nov 2026 00:00:00 GMT"))
                .isFalse();
        assertThat(holds(Conditions.dateInPast(), "Sunset", "Sun, 01 Nov 2026 00:00:00 GMT")).isTrue();
        assertThat(holds(Conditions.dateInPast(), "Sunset", "Sun, 22 Nov 2026 00:00:00 GMT")).isTrue(); // at now
        assertThat(holds(Conditions.dateInPast(), "Sunset", "Mon, 23 Nov 2026 00:00:00 GMT")).isFalse();
    }

    @Test
    void structuredFieldDateIsAccepted() {
        assertThat(holds(Conditions.dateInPast(), "Deprecation", "@1688169599")).isTrue();
    }

    @Test
    void injectedClockDrivesDateConditions() {
        Clock in2050 = Clock.fixed(Instant.parse("2050-01-01T00:00:00Z"), ZoneOffset.UTC);
        assertThat(holds(in2050, Conditions.dateInPast(), "Sunset", "Sat, 31 Dec 2050 23:59:59 GMT")).isFalse();
    }

    @Test
    void belowIsStrict() {
        assertThat(holds(Conditions.below(10), "X-Remaining", "10")).isFalse();
        assertThat(holds(Conditions.below(10), "X-Remaining", "3")).isTrue();
        assertThat(holds(Conditions.below(10), "X-Remaining", " -1 ")).isTrue();
        assertThat(holds(Conditions.below(10), "X-Remaining", "3.5")).isFalse();
        assertThat(holds(Conditions.below(10), "X-Remaining", "99999999999999999999")).isFalse();
    }

    @Test
    void negativeWindowIsRejected() {
        assertThatThrownBy(() -> Conditions.dateWithin(Duration.ofDays(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void conditionsHaveValueEquality() {
        assertThat(Conditions.matches("a+")).isEqualTo(Conditions.matches("a+")).hasSameHashCodeAs(
                Conditions.matches("a+"));
        assertThat(Conditions.below(3)).isEqualTo(Conditions.below(3));
        assertThat(Conditions.present()).isEqualTo(new Condition.Present());
    }
}
