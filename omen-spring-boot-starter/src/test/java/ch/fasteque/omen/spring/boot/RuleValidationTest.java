package ch.fasteque.omen.spring.boot;

import static ch.fasteque.omen.spring.boot.TestResponses.starterOnly;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** spring-boot-starter spec: invalid rule configuration fails startup with a message naming the property. */
class RuleValidationTest {

    /** Starts the context with {@code properties} and returns every message in the startup failure's cause chain. */
    private static String startupFailure(String... properties) {
        StringBuilder messages = new StringBuilder();
        starterOnly().withPropertyValues(properties).run(context -> {
            assertThat(context).hasFailed();
            for (Throwable t = context.getStartupFailure(); t != null; t = t.getCause()) {
                messages.append(t.getMessage()).append('\n');
            }
        });
        return messages.toString();
    }

    @Test
    void twoConditionsInOneBranch() {
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].present=true",
                "omen.rules.flag.branches[0].equals=on",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("omen.rules.flag.branches[0] must set exactly one condition")
                .contains("found present, equals");
    }

    @Test
    void missingHeader() {
        assertThat(startupFailure(
                "omen.rules.flag.branches[0].present=true",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("omen.rules.flag.header must name a header");
    }

    @Test
    void idClashWithAPreset() {
        assertThat(startupFailure(
                "omen.rules.deprecation.header=X-Flag",
                "omen.rules.deprecation.branches[0].present=true",
                "omen.rules.deprecation.branches[0].level=warn"))
                .contains("omen.rules.deprecation has the same id as the deprecation preset");
    }

    @Test
    void presetIdFreeWhenPresetDisabled() {
        // rate-limit is off by default, so its id is free for a custom rule.
        starterOnly().withPropertyValues(
                "omen.rules.rate-limit.header=X-Flag",
                "omen.rules.rate-limit.branches[0].present=true",
                "omen.rules.rate-limit.branches[0].level=warn").run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void branchWithNoCondition() {
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("omen.rules.flag.branches[0] must set exactly one condition")
                .contains("found none");
    }

    @Test
    void falseBooleanConditionCountsAsUnset() {
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].present=false",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("found none");
    }

    @Test
    void missingLevel() {
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].present=true"))
                .contains("omen.rules.flag.branches[0].level must be set");
    }

    @Test
    void invalidRegex() {
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].matches=(unclosed",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("omen.rules.flag.branches[0].matches is not a valid regular expression");
    }

    @Test
    void ruleWithNoBranches() {
        assertThat(startupFailure("omen.rules.flag.header=X-Flag"))
                .contains("omen.rules.flag.branches must contain at least one branch");
    }

    @Test
    void negativeWindows() {
        assertThat(startupFailure("omen.deprecation.sunset-within=-1d"))
                .contains("omen.deprecation.sunset-within must be zero or positive");
        assertThat(startupFailure(
                "omen.rules.flag.header=X-Flag",
                "omen.rules.flag.branches[0].date-within=-2d",
                "omen.rules.flag.branches[0].level=warn"))
                .contains("omen.rules.flag.branches[0].date-within must be zero or positive");
    }

    @Test
    void unknownLevelIsRejectedByBinding() {
        assertThat(startupFailure("omen.strict.minimum-level=loud")).contains("omen.strict.minimum-level");
    }
}
