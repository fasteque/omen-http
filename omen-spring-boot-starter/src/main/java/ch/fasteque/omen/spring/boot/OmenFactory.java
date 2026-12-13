package ch.fasteque.omen.spring.boot;

import ch.fasteque.omen.MatchListener;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.DeprecationPreset;
import ch.fasteque.omen.preset.Presets;
import ch.fasteque.omen.preset.RateLimitPreset;
import java.util.Map;
import java.util.stream.Stream;

/** Builds an {@link Omen} from validated {@link OmenProperties}. */
final class OmenFactory {

    private OmenFactory() {
    }

    static Omen create(OmenProperties properties, Stream<NoticeListener> listeners,
            Stream<MatchListener> matchListeners) {
        Omen.Builder builder = Omen.builder().logging(properties.isLogging());

        OmenProperties.Deprecation deprecation = properties.getDeprecation();
        if (deprecation.isEnabled()) {
            DeprecationPreset preset = Presets.deprecation().sunsetWithin(deprecation.getSunsetWithin());
            if (!deprecation.isSunsetOnce()) {
                preset.sunsetAlways();
            }
            builder.preset(preset);
        }

        OmenProperties.RateLimit rateLimit = properties.getRateLimit();
        if (rateLimit.isEnabled()) {
            RateLimitPreset preset = Presets.rateLimit().below(rateLimit.getBelow()).level(rateLimit.getLevel());
            builder.preset(rateLimit.isOnce() ? preset.once() : preset.always());
        }

        for (Map.Entry<String, OmenProperties.Rule> rule : properties.getRules().entrySet()) {
            builder.rule(rule(rule.getKey(), rule.getValue()));
        }

        if (properties.getStrict().isEnabled()) {
            builder.strict(properties.getStrict().getMinimumLevel());
        }
        listeners.forEach(builder::listener);
        matchListeners.forEach(builder::matchListener);
        return builder.build();
    }

    private static Rule.Branches rule(String id, OmenProperties.Rule properties) {
        Rule.When stage = Rule.header(properties.getHeader()).id(id);
        Rule.Branches rule = null;
        for (OmenProperties.Branch branch : properties.getBranches()) {
            rule = condition(stage, branch).log(branch.getLevel());
            rule = branch.isOnce() ? rule.once() : rule.always();
            stage = rule;
        }
        return rule;
    }

    /** Starts the branch's one condition; {@link OmenProperties#validate} guarantees exactly one is set. */
    private static Rule.LevelStage condition(Rule.When stage, OmenProperties.Branch branch) {
        if (Boolean.TRUE.equals(branch.getPresent())) {
            return stage.whenPresent();
        }
        if (branch.getEquals() != null) {
            return stage.whenEquals(branch.getEquals());
        }
        if (branch.getMatches() != null) {
            return stage.whenMatches(branch.getMatches());
        }
        if (branch.getDateWithin() != null) {
            return stage.whenDateWithin(branch.getDateWithin());
        }
        if (Boolean.TRUE.equals(branch.getDateInPast())) {
            return stage.whenDateInPast();
        }
        return stage.whenBelow(branch.getBelow());
    }
}
