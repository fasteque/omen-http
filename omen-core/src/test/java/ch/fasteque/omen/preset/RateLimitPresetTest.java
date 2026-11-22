package ch.fasteque.omen.preset;

import static ch.fasteque.omen.preset.PresetTesting.get;
import static ch.fasteque.omen.preset.PresetTesting.omen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RateLimitPresetTest {

    private static final String URI = "https://api.example.com/v1/search";

    private static List<Notice> evaluate(RateLimitPreset preset, String... headers) {
        return omen().preset(preset).build().evaluate(get(URI, headers));
    }

    private static Notice single(RateLimitPreset preset, String... headers) {
        List<Notice> notices = evaluate(preset, headers);
        assertThat(notices).hasSize(1);
        return notices.get(0);
    }

    @Test
    void legacyHeader() {
        Notice n = single(Presets.rateLimit(), "X-RateLimit-Remaining", "3");
        assertThat(n.attributes()).isEqualTo(Map.of("remaining", "3", "source", "X-RateLimit-Remaining"));
        assertThat(n.ruleId()).isEqualTo("rate-limit");
        assertThat(n.level()).isEqualTo(Level.WARN);
        assertThat(n.header()).isEqualTo("X-RateLimit-Remaining");
        assertThat(n.values()).containsExactly("3");
    }

    @Test
    void earlierDraftHeader() {
        assertThat(single(Presets.rateLimit(), "RateLimit-Remaining", "7").attributes())
                .containsEntry("remaining", "7").containsEntry("source", "RateLimit-Remaining");
    }

    @Test
    void currentDraftSeveralPoliciesLowestWins() {
        Notice n = single(Presets.rateLimit(), "RateLimit", "\"burst\";r=40;t=1, \"daily\";r=5;t=3600");
        assertThat(n.attributes()).containsExactly(
                Map.entry("remaining", "5"), Map.entry("source", "RateLimit"),
                Map.entry("reset", "3600"), Map.entry("policy", "daily"));
        assertThat(n.message()).contains("5 request(s) remaining", "policy daily", "resets in 3600 s");
    }

    @Test
    void currentDraftAcrossMultipleFieldLines() {
        Notice n = single(Presets.rateLimit(), "RateLimit", "\"burst\";r=40;t=1", "RateLimit", "\"daily\";r=5;t=3600");
        assertThat(n.attributes()).containsEntry("policy", "daily");
    }

    @Test
    void lowestAcrossSources() {
        Notice n = single(Presets.rateLimit(), "RateLimit", "\"daily\";r=8;t=60", "X-RateLimit-Remaining", "2");
        assertThat(n.attributes()).isEqualTo(Map.of("remaining", "2", "source", "X-RateLimit-Remaining"));
    }

    @Test
    void malformedSourceIgnored() {
        Notice n = single(Presets.rateLimit(), "X-RateLimit-Remaining", "lots", "RateLimit-Remaining", "4");
        assertThat(n.attributes()).containsEntry("remaining", "4");
        assertThat(evaluate(Presets.rateLimit(), "RateLimit", "\"daily\";r=five")).isEmpty();
        assertThat(evaluate(Presets.rateLimit(), "RateLimit", "\"daily\";t=60")).isEmpty();
        assertThat(evaluate(Presets.rateLimit(), "RateLimit", "limit=100, remaining=1, reset=5")).isEmpty();
    }

    @Test
    void noSource() {
        assertThat(evaluate(Presets.rateLimit(), "X-Other", "1")).isEmpty();
    }

    @Test
    void rateLimitPolicyIsIgnored() {
        assertThat(evaluate(Presets.rateLimit(),
                "RateLimit", "\"daily\";r=50;t=60", "RateLimit-Policy", "\"daily\";q=1000;w=86400")).isEmpty();
        Notice n = single(Presets.rateLimit(),
                "RateLimit", "\"daily\";r=5;t=60", "RateLimit-Policy", "\"daily\";q=1000;w=86400");
        assertThat(n.attributes()).containsOnlyKeys("remaining", "source", "reset", "policy");
    }

    @Test
    void belowDefaultThresholdFiresEveryTime() {
        Omen omen = omen().preset(Presets.rateLimit()).build();
        assertThat(omen.evaluate(get(URI, "X-RateLimit-Remaining", "9"))).hasSize(1);
        assertThat(omen.evaluate(get(URI, "X-RateLimit-Remaining", "9"))).hasSize(1);
    }

    @Test
    void atThresholdIsQuiet() {
        assertThat(evaluate(Presets.rateLimit(), "X-RateLimit-Remaining", "10")).isEmpty();
    }

    @Test
    void customThreshold() {
        assertThat(single(Presets.rateLimit().below(100), "X-RateLimit-Remaining", "50").level())
                .isEqualTo(Level.WARN);
    }

    @Test
    void onceLevelAndId() {
        Omen omen = omen().preset(Presets.rateLimit().once().level(Level.ERROR).id("quota")).build();
        List<Notice> first = omen.evaluate(get(URI, "X-RateLimit-Remaining", "1"));
        assertThat(first).extracting(Notice::level, Notice::ruleId).containsExactly(
                org.assertj.core.groups.Tuple.tuple(Level.ERROR, "quota"));
        assertThat(omen.evaluate(get(URI, "X-RateLimit-Remaining", "1"))).isEmpty();
        Omen again = omen().preset(Presets.rateLimit().once().always()).build();
        assertThat(again.evaluate(get(URI, "X-RateLimit-Remaining", "1"))).hasSize(1);
        assertThat(again.evaluate(get(URI, "X-RateLimit-Remaining", "1"))).hasSize(1);
        assertThatThrownBy(() -> Presets.rateLimit().id("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Presets.rateLimit().level(null)).isInstanceOf(NullPointerException.class);
    }
}
