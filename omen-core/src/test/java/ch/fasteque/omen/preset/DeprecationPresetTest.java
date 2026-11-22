package ch.fasteque.omen.preset;

import static ch.fasteque.omen.preset.PresetTesting.get;
import static ch.fasteque.omen.preset.PresetTesting.omen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeprecationPresetTest {

    private static final String USERS = "https://api.example.com/v1/users";
    private static final String FAR_SUNSET = "Sat, 31 Dec 2050 23:59:59 GMT";

    private static Omen defaults() {
        return omen().preset(Presets.deprecation()).build();
    }

    private static Notice single(Omen omen, String... headers) {
        List<Notice> notices = omen.evaluate(get(USERS, headers));
        assertThat(notices).hasSize(1);
        return notices.get(0);
    }

    @Test
    void rfc9745Date() {
        Notice n = single(defaults(), "Deprecation", "@1688169599");
        assertThat(n.attributes()).containsEntry("deprecation", "2023-06-30T23:59:59Z");
        assertThat(n.ruleId()).isEqualTo("deprecation");
        assertThat(n.header()).isEqualTo("Deprecation");
        assertThat(n.values()).containsExactly("@1688169599");
    }

    @Test
    void httpDateSeenInPractice() {
        Notice n = single(defaults(), "Deprecation", "Fri, 30 Jun 2023 23:59:59 GMT");
        assertThat(n.attributes()).containsEntry("deprecation", "2023-06-30T23:59:59Z");
    }

    @Test
    void legacyTrueMeansDeprecatedWithoutDate() {
        Notice n = single(defaults(), "Deprecation", "TRUE");
        assertThat(n.level()).isEqualTo(Level.WARN);
        assertThat(n.attributes()).containsEntry("deprecation", "true");
    }

    @Test
    void malformedDeprecationIsIgnored() {
        assertThat(defaults().evaluate(get(USERS, "Deprecation", "yes please"))).isEmpty();
        assertThat(defaults().evaluate(get(USERS, "Sunset", "soon-ish"))).isEmpty();
    }

    @Test
    void sunsetIsParsedAsHttpDate() {
        Notice n = single(defaults(), "Sunset", FAR_SUNSET);
        assertThat(n.attributes()).containsEntry("sunset", "2050-12-31T23:59:59Z");
        // A structured-field date is not an HTTP-date.
        assertThat(defaults().evaluate(get(USERS, "Sunset", "@2556143999"))).isEmpty();
    }

    @Test
    void successorAndPolicyLinks() {
        Notice n = single(defaults(), "Deprecation", "@1688169599", "Link",
                "<https://developer.example.com/deprecation>; rel=\"deprecation\", </v2/users>; rel=\"successor-version\"");
        assertThat(n.attributes())
                .containsEntry("link.deprecation", "https://developer.example.com/deprecation")
                .containsEntry("link.successor-version", "https://api.example.com/v2/users")
                .doesNotContainKey("link.sunset");
        assertThat(n.message()).contains("successor: https://api.example.com/v2/users");
    }

    @Test
    void sunsetLinkRelation() {
        Notice n = single(defaults(), "Sunset", FAR_SUNSET, "Link", "<https://e.com/policy>; rel=sunset");
        assertThat(n.attributes()).containsEntry("link.sunset", "https://e.com/policy");
    }

    @Test
    void linkAloneNeverTriggers() {
        assertThat(defaults().evaluate(get(USERS, "Link", "<https://example.com/d>; rel=\"deprecation\""))).isEmpty();
    }

    @Test
    void futureDeprecationIsInfoOnce() {
        Omen omen = defaults();
        Notice n = single(omen, "Deprecation", "@1830297600");
        assertThat(n.level()).isEqualTo(Level.INFO);
        assertThat(n.attributes()).containsEntry("deprecation", "2028-01-01T00:00:00Z");
        assertThat(omen.evaluate(get(USERS, "Deprecation", "@1830297600"))).isEmpty();
    }

    @Test
    void deprecatedNowIsWarnOnce() {
        Omen omen = defaults();
        Notice n = single(omen, "Deprecation", "@1688169599", "Sunset", FAR_SUNSET);
        assertThat(n.level()).isEqualTo(Level.WARN);
        assertThat(n.attributes()).containsEntry("sunset", "2050-12-31T23:59:59Z");
        assertThat(n.message()).contains("deprecated since 2023-06-30T23:59:59Z", "sunset at 2050-12-31T23:59:59Z");
        assertThat(omen.evaluate(get(USERS, "Deprecation", "@1688169599", "Sunset", FAR_SUNSET))).isEmpty();
    }

    @Test
    void sunsetWithinWindowIsErrorOnce() {
        Omen omen = defaults();
        Notice n = single(omen, "Deprecation", "true", "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT");
        assertThat(n.level()).isEqualTo(Level.ERROR);
        assertThat(n.header()).isEqualTo("Sunset");
        assertThat(n.message()).contains("sunset in 23 day(s)");
        assertThat(omen.evaluate(get(USERS, "Deprecation", "true", "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT")))
                .isEmpty();
    }

    @Test
    void sunsetPassedIsError() {
        Notice n = single(defaults(), "Sunset", "Sun, 01 Nov 2026 00:00:00 GMT");
        assertThat(n.level()).isEqualTo(Level.ERROR);
        assertThat(n.message()).contains("sunset passed");
    }

    @Test
    void escalatesFromWarnToErrorOnTheSameEndpoint() {
        Omen omen = defaults();
        assertThat(single(omen, "Deprecation", "true", "Sunset", FAR_SUNSET).level()).isEqualTo(Level.WARN);
        assertThat(single(omen, "Deprecation", "true", "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT").level())
                .isEqualTo(Level.ERROR);
    }

    @Test
    void farSunsetWithoutDeprecationIsInfoOnce() {
        Omen omen = defaults();
        Notice n = single(omen, "Sunset", FAR_SUNSET);
        assertThat(n.level()).isEqualTo(Level.INFO);
        assertThat(n.header()).isEqualTo("Sunset");
        assertThat(omen.evaluate(get(USERS, "Sunset", FAR_SUNSET))).isEmpty();
    }

    @Test
    void errorAlways() {
        Omen omen = omen().preset(Presets.deprecation().sunsetAlways()).build();
        assertThat(single(omen, "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT").level()).isEqualTo(Level.ERROR);
        assertThat(single(omen, "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT").level()).isEqualTo(Level.ERROR);
    }

    @Test
    void shorterWindow() {
        Omen omen = omen().preset(Presets.deprecation().sunsetWithin(Duration.ofDays(7))).build();
        assertThat(single(omen, "Sunset", "Tue, 15 Dec 2026 00:00:00 GMT").level()).isNotEqualTo(Level.ERROR);
    }

    @Test
    void customId() {
        Omen omen = omen().preset(Presets.deprecation().id("api-lifecycle")).build();
        assertThat(single(omen, "Deprecation", "true").ruleId()).isEqualTo("api-lifecycle");
        assertThatThrownBy(() -> Presets.deprecation().id(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Presets.deprecation().sunsetWithin(Duration.ofDays(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void firstValidValueWinsWhenRepeated() {
        Notice n = single(defaults(), "Deprecation", "garbage", "Deprecation", "@1688169599");
        assertThat(n.attributes()).containsEntry("deprecation", "2023-06-30T23:59:59Z");
    }

    @Test
    void strictModeFailsOnDeprecatedButNotOnAnnouncedDeprecation() {
        Omen strict = omen().strict().preset(Presets.deprecation()).build();
        assertThat(strict.evaluate(get(USERS, "Deprecation", "@1830297600"))).hasSize(1);
        assertThatThrownBy(() -> strict.evaluate(get(USERS, "Deprecation", "true")))
                .isInstanceOf(ch.fasteque.omen.OmenStrictModeException.class);
    }
}
