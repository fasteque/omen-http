package ch.fasteque.omen.example;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.ResponseInfo;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.Presets;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The example from the project brief, written against the public API only. */
class BriefExampleTest {

    @Test
    void briefExampleReportsAllThreeSignalsInRuleOrder() {
        List<Notice> handled = new ArrayList<>();

        Omen omen = Omen.builder()
            .preset(Presets.deprecation())
            .preset(Presets.rateLimit().below(10))
            .rule(Rule.header("X-Api-Warn")
                .whenPresent()
                .log(Level.WARN).once())
            .listener(notice -> { handled.add(notice); })
            .build();

        ResponseInfo response = new ResponseInfo("GET", URI.create("https://api.example.com/v1/users/42"), 200,
                Map.of(
                        "Deprecation", List.of("true"),
                        "Link", List.of("</v2/users/42>; rel=\"successor-version\""),
                        "X-RateLimit-Remaining", List.of("3"),
                        "X-Api-Warn", List.of("this endpoint is going away")));

        List<Notice> notices = omen.evaluate(response);

        assertThat(notices).extracting(Notice::ruleId).containsExactly("deprecation", "rate-limit", "x-api-warn");
        assertThat(notices).extracting(Notice::level).containsExactly(Level.WARN, Level.WARN, Level.WARN);
        assertThat(notices.get(0).attributes())
                .containsEntry("link.successor-version", "https://api.example.com/v2/users/42");
        assertThat(handled).isEqualTo(notices);

        // Deprecation and X-Api-Warn are once per endpoint; the rate-limit warning repeats.
        assertThat(omen.evaluate(response)).extracting(Notice::ruleId).containsExactly("rate-limit");
    }
}
