/**
 * Omen: rules over HTTP response headers.
 *
 * <p>Build an {@link ch.fasteque.omen.Omen} instance with {@link ch.fasteque.omen.Rule}s and presets, then call
 * {@link ch.fasteque.omen.Omen#evaluate(ch.fasteque.omen.ResponseInfo)} for each response. Defaults:
 * <ul>
 *   <li>rule branches fire {@code once} per endpoint and level; call {@code always()} to fire on every response;</li>
 *   <li>"once" is remembered per {@code Omen} instance, in a store bounded to
 *       {@value ch.fasteque.omen.Omen#DEFAULT_MAX_DEDUP_KEYS} keys that is cleared when full;</li>
 *   <li>strict mode is off; {@link ch.fasteque.omen.Omen.Builder#strict()} fails on notices at
 *       {@link ch.fasteque.omen.Level#WARN} or above;</li>
 *   <li>notices are logged to the platform logger {@code ch.fasteque.omen}; malformed header values are ignored and
 *       logged once at DEBUG.</li>
 * </ul>
 */
package ch.fasteque.omen;
