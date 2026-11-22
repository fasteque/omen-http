package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fasteque.omen.TestSupport.RecordingSink;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class RuleTest {

    private static final String URI = "https://api.example.com/v1/users";

    private static Omen sunsetEscalation() {
        return TestSupport.builder(new RecordingSink())
                .rule(Rule.header("Sunset")
                        .whenDateWithin(Duration.ofDays(30)).log(Level.ERROR).always()
                        .whenPresent().log(Level.WARN).always())
                .build();
    }

    @Test
    void mostSevereBranchFirst() {
        // now is 2026-11-22: 5 days later
        List<Notice> notices = sunsetEscalation().evaluate(get(URI, "Sunset", "Fri, 27 Nov 2026 00:00:00 GMT"));
        assertThat(notices).extracting(Notice::level).containsExactly(Level.ERROR);
    }

    @Test
    void fallsThroughToLaterBranch() {
        // 200 days later: 2027-06-10
        List<Notice> notices = sunsetEscalation().evaluate(get(URI, "Sunset", "Thu, 10 Jun 2027 00:00:00 GMT"));
        assertThat(notices).extracting(Notice::level).containsExactly(Level.WARN);
    }

    @Test
    void orThroughTwoSameLevelBranches() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("Sunset")
                        .whenDateWithin(Duration.ofDays(30)).log(Level.ERROR)
                        .whenDateInPast().log(Level.ERROR))
                .build();
        // 10 days ago
        assertThat(omen.evaluate(get(URI, "Sunset", "Thu, 12 Nov 2026 00:00:00 GMT")))
                .extracting(Notice::level).containsExactly(Level.ERROR);
        // the two ERROR branches share one once slot per endpoint
        assertThat(omen.evaluate(get(URI, "Sunset", "Fri, 27 Nov 2026 00:00:00 GMT"))).isEmpty();
        assertThat(omen.evaluate(get(URI, "Sunset", "Thu, 10 Jun 2027 00:00:00 GMT"))).isEmpty(); // neither holds
    }

    @Test
    void branchesAreOnceByDefault() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .build();
        assertThat(omen.evaluate(get(URI, "X-Api-Warn", "a"))).hasSize(1);
        assertThat(omen.evaluate(get(URI, "X-Api-Warn", "a"))).isEmpty();
    }

    @Test
    void onceCanBeSetExplicitlyAndAlwaysOverridesIt() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).once().always())
                .build();
        assertThat(omen.evaluate(get(URI, "X-Api-Warn", "a"))).hasSize(1);
        assertThat(omen.evaluate(get(URI, "X-Api-Warn", "a"))).hasSize(1);
    }

    @Test
    void defaultIdIsLowerCasedHeaderName() {
        assertThat(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).toRule().id()).isEqualTo("x-api-warn");
        assertThat(Rule.header("X-Api-Warn").id("custom").whenPresent().log(Level.WARN).build().id())
                .isEqualTo("custom");
    }

    @Test
    void ruleCarriesHeaderAsSpelledInTheRule() {
        Omen omen = TestSupport.builder(new RecordingSink())
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .build();
        Notice notice = omen.evaluate(get(URI, "x-api-warn", "soon")).get(0);
        assertThat(notice.header()).isEqualTo("X-Api-Warn");
        assertThat(notice.ruleId()).isEqualTo("x-api-warn");
    }

    @Test
    void builderSnapshotsAreIndependent() {
        Rule.Branches builder = Rule.header("X-A").whenPresent().log(Level.WARN);
        Rule first = builder.toRule();
        Rule second = builder.toRule();
        assertThat(first).isNotSameAs(second);
        assertThat(first.toRule()).isSameAs(first);
    }

    @Test
    void invalidDefinitionsAreRejected() {
        assertThatThrownBy(() -> Rule.header(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Rule.header("X").id(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Rule.header("X").whenPresent().log(null))
                .isInstanceOf(NullPointerException.class);
    }
}
