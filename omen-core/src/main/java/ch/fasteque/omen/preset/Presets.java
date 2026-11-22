package ch.fasteque.omen.preset;

/**
 * Entry point for Omen's ready-made rules. Pass them to {@code Omen.Builder.preset(...)}:
 * <pre>{@code
 * Omen.builder()
 *     .preset(Presets.deprecation())
 *     .preset(Presets.rateLimit().below(10))
 *     .build();
 * }</pre>
 */
public final class Presets {

    private Presets() {
    }

    /**
     * Returns the {@code Deprecation} / {@code Sunset} / {@code Link} rule with its defaults, see
     * {@link DeprecationPreset}.
     *
     * @return a new preset
     */
    public static DeprecationPreset deprecation() {
        return new DeprecationPreset();
    }

    /**
     * Returns the remaining-quota rule with its defaults, see {@link RateLimitPreset}.
     *
     * @return a new preset
     */
    public static RateLimitPreset rateLimit() {
        return new RateLimitPreset();
    }
}
