/**
 * Omen for Micrometer: {@link ch.fasteque.omen.micrometer.OmenMetrics} counts every rule match as the
 * {@code omen.matches} counter.
 *
 * <p>Micrometer is optional ({@code requires static}): applications supply their own {@code micrometer-core}.
 */
module ch.fasteque.omen.micrometer {
    requires transitive ch.fasteque.omen;
    requires static micrometer.core;

    exports ch.fasteque.omen.micrometer;
}
