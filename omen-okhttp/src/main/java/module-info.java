/**
 * Omen for OkHttp: an {@code okhttp3.Interceptor} that runs every response through Omen's rules.
 *
 * <p>Requiring this module also gives access to the {@code ch.fasteque.omen} API and to OkHttp.
 */
module ch.fasteque.omen.okhttp {
    requires transitive ch.fasteque.omen;
    requires transitive okhttp3;

    exports ch.fasteque.omen.okhttp;
}
