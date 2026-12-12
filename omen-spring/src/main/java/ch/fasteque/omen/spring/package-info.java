/**
 * Spring adapters for Omen, for Spring Framework 7.x.
 *
 * <ul>
 *   <li>{@link ch.fasteque.omen.spring.OmenClientHttpRequestInterceptor} for {@code RestClient} and
 *       {@code RestTemplate}. Needs only {@code spring-web}.</li>
 *   <li>{@link ch.fasteque.omen.spring.OmenExchangeFilterFunction} for {@code WebClient}. Needs
 *       {@code spring-webflux} and Reactor.</li>
 * </ul>
 *
 * <pre>{@code
 * RestClient restClient = RestClient.builder()
 *     .requestInterceptor(new OmenClientHttpRequestInterceptor(omen))
 *     .build();
 *
 * WebClient webClient = WebClient.builder()
 *     .filter(new OmenExchangeFilterFunction(omen))
 *     .build();
 * }</pre>
 *
 * <p>Spring and Reactor are optional dependencies of this module: it publishes only {@code omen-core} as a
 * dependency, and applications supply their own Spring Framework 7.x (for example through Spring Boot's dependency
 * management). Using an adapter without its Spring module on the classpath fails with
 * {@code NoClassDefFoundError}.
 *
 * <p>Outside strict mode both adapters are read-only: they never change the request, the response or the outcome of
 * the call. In strict mode a failing response is released and Omen's
 * {@link ch.fasteque.omen.OmenStrictModeException} surfaces unchanged: thrown by {@code RestClient} and
 * {@code RestTemplate} (not wrapped in a {@code RestClientException}), and as the error signal of a
 * {@code WebClient} response.
 */
package ch.fasteque.omen.spring;
