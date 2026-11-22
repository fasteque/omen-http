/**
 * Omen core: watches HTTP response headers on the client side and reacts to them with rules.
 *
 * <p>Only {@code ch.fasteque.omen} and {@code ch.fasteque.omen.preset} are public API; everything under
 * {@code ch.fasteque.omen.internal} is an implementation detail.
 */
module ch.fasteque.omen {
    exports ch.fasteque.omen;
    exports ch.fasteque.omen.preset;
}
