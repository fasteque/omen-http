/**
 * Micrometer metrics for Omen: register {@link ch.fasteque.omen.micrometer.OmenMetrics} as a match listener to count
 * every rule match, including the repeats that {@code once} keeps out of the logs.
 *
 * <pre>{@code
 * Omen omen = Omen.builder()
 *     .preset(Presets.deprecation())
 *     .matchListener(new OmenMetrics(meterRegistry))
 *     .build();
 * }</pre>
 */
package ch.fasteque.omen.micrometer;
