/**
 * Omen for Spring: a {@code ClientHttpRequestInterceptor} for {@code RestTemplate} and {@code RestClient}, and an
 * {@code ExchangeFilterFunction} for {@code WebClient}, that run every response through Omen's rules.
 *
 * <p>Spring and Reactor are optional ({@code requires static}): applications supply their own Spring Framework 7.x.
 * The {@code RestTemplate}/{@code RestClient} adapter needs only {@code spring.web}.
 */
module ch.fasteque.omen.spring {
    requires transitive ch.fasteque.omen;
    requires static spring.web;
    requires static spring.webflux;
    requires static reactor.core;

    exports ch.fasteque.omen.spring;
}
