package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.evaluate;
import static ch.fasteque.omen.spring.boot.TestResponses.response;
import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.ResponseInfo;
import ch.fasteque.omen.Rule;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** spring-boot-starter spec: custom rules from properties. */
class RulePropertiesTest {

    private static String httpDateInDays(int days) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plusDays(days));
    }

    @Test
    void escalatingBranches() {
        starterOnly().withPropertyValues(
                "omen.deprecation.enabled=false",
                "omen.rules.retirement.header=X-Api-Retirement",
                "omen.rules.retirement.branches[0].date-in-past=true",
                "omen.rules.retirement.branches[0].level=error",
                "omen.rules.retirement.branches[1].date-within=30d",
                "omen.rules.retirement.branches[1].level=warn",
                "omen.rules.retirement.branches[2].present=true",
                "omen.rules.retirement.branches[2].level=info").run(context -> {
                    assertThat(evaluate(context, "X-Api-Retirement", httpDateInDays(-3)))
                            .extracting(Notice::ruleId, Notice::level).containsExactly(
                                    org.assertj.core.groups.Tuple.tuple("retirement", Level.ERROR));
                    assertThat(evaluate(context, "X-Api-Retirement", httpDateInDays(10)))
                            .extracting(Notice::ruleId, Notice::level).containsExactly(
                                    org.assertj.core.groups.Tuple.tuple("retirement", Level.WARN));
                    assertThat(evaluate(context, "X-Api-Retirement", httpDateInDays(100)))
                            .extracting(Notice::ruleId, Notice::level).containsExactly(
                                    org.assertj.core.groups.Tuple.tuple("retirement", Level.INFO));
                });
    }

    /** Values that exercise every condition, both matching and not matching. */
    private static final List<String> VALUES = List.of("on", "off", "v1.2", "v2.0", "3", "5", "12", "abc",
            httpDateInDays(-2), httpDateInDays(3), httpDateInDays(30));

    @Test
    void everyConditionIsAvailable() {
        assertSameAsJava("present: true", "present=true", Rule.When::whenPresent);
        assertSameAsJava("equals: on", "equals=on", w -> w.whenEquals("on"));
        assertSameAsJava("matches: v1\\..*", "matches=v1\\..*", w -> w.whenMatches("v1\\..*"));
        assertSameAsJava("date-within: 7d", "date-within=7d", w -> w.whenDateWithin(Duration.ofDays(7)));
        assertSameAsJava("date-in-past: true", "date-in-past=true", Rule.When::whenDateInPast);
        assertSameAsJava("below: 5", "below=5", w -> w.whenBelow(5));
    }

    private static void assertSameAsJava(String description, String condition,
            Function<Rule.When, Rule.LevelStage> java) {
        Omen twin = Omen.builder().logging(false)
                .rule(java.apply(Rule.header("X-Value").id("value")).log(Level.WARN).always())
                .build();
        starterOnly().withPropertyValues(
                "omen.logging=false",
                "omen.deprecation.enabled=false",
                "omen.rules.value.header=X-Value",
                "omen.rules.value.branches[0]." + condition,
                "omen.rules.value.branches[0].level=warn",
                "omen.rules.value.branches[0].once=false").run(context -> {
                    Omen configured = context.getBean(Omen.class);
                    int matched = 0;
                    for (String value : VALUES) {
                        ResponseInfo response = response("X-Value", value);
                        List<Notice> expected = twin.evaluate(response);
                        assertThat(configured.evaluate(response))
                                .as("%s on value %s", description, value)
                                .extracting(Notice::ruleId, Notice::level, Notice::values)
                                .containsExactlyElementsOf(expected.stream()
                                        .map(n -> org.assertj.core.groups.Tuple.tuple(n.ruleId(), n.level(), n.values()))
                                        .toList());
                        matched += expected.size();
                    }
                    ResponseInfo absent = response();
                    assertThat(configured.evaluate(absent)).as("%s without the header", description).isEmpty();
                    assertThat(twin.evaluate(absent)).isEmpty();
                    // Every condition matches some values; all but "present" also reject some present values.
                    assertThat(matched).as("%s matches some value", description).isPositive();
                    if (!condition.startsWith("present")) {
                        assertThat(matched).as("%s rejects some value", description).isLessThan(VALUES.size());
                    }
                });
    }

    @Test
    void alwaysInsteadOfOnce() {
        starterOnly().withPropertyValues(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].equals=on",
                "omen.rules.flag.branches[0].level=warn",
                "omen.rules.flag.branches[0].once=false").run(context -> {
                    assertThat(evaluate(context, "X-Flag", "on")).hasSize(1);
                    assertThat(evaluate(context, "X-Flag", "on")).hasSize(1);
                });
        // Control: once is the default.
        starterOnly().withPropertyValues(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].equals=on",
                "omen.rules.flag.branches[0].level=warn").run(context -> {
                    assertThat(evaluate(context, "X-Flag", "on")).hasSize(1);
                    assertThat(evaluate(context, "X-Flag", "on")).isEmpty();
                });
    }

    @Test
    void rulesAlongsidePresets() {
        starterOnly().withPropertyValues(
                "omen.rate-limit.enabled=true",
                "omen.rules.api-warn.header=X-Api-Warn",
                "omen.rules.api-warn.branches[0].present=true",
                "omen.rules.api-warn.branches[0].level=warn").run(context -> assertThat(evaluate(context,
                        "Deprecation", "@1688169599", "RateLimit-Remaining", "3", "X-Api-Warn", "retiring"))
                        .extracting(Notice::ruleId)
                        .containsExactlyInAnyOrder("deprecation", "rate-limit", "api-warn"));
    }

    @Test
    void ruleOrderFollowsConfiguration() {
        starterOnly().withPropertyValues(
                "omen.deprecation.enabled=false",
                "omen.rules.second.header=X-B",
                "omen.rules.second.branches[0].present=true",
                "omen.rules.second.branches[0].level=warn",
                "omen.rules.first.header=X-A",
                "omen.rules.first.branches[0].present=true",
                "omen.rules.first.branches[0].level=warn").run(context -> assertThat(
                        evaluate(context, "X-A", "1", "X-B", "1")).extracting(Notice::ruleId)
                        .containsExactly("second", "first"));
    }
}
