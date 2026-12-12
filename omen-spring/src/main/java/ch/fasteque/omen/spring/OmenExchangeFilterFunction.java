package ch.fasteque.omen.spring;

import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.ResponseInfo;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;

/**
 * A Spring {@link ExchangeFilterFunction} that runs every response of a {@code WebClient} through
 * {@link Omen#evaluate(ResponseInfo)}.
 *
 * <pre>{@code
 * WebClient webClient = WebClient.builder()
 *     .filter(new OmenExchangeFilterFunction(omen))
 *     .build();
 * }</pre>
 *
 * <p>Needs {@code spring-webflux} and Reactor on the classpath.
 *
 * <h2>What is evaluated</h2>
 * For each exchange (each subscription to a request) the filter passes Omen the request method and URL, the status
 * code, and every response header (repeated headers keep all their values, in order). Request headers and the
 * response body are never looked at.
 *
 * <h2>Read-only outside strict mode</h2>
 * Unless Omen is in strict mode, the filter forwards the request unchanged and emits the very response it received,
 * without reading its body. It never signals an error of its own and never changes whether a call succeeds:
 * connection failures pass through untouched, and an unexpected failure inside the adapter is logged once at WARNING
 * on the {@code ch.fasteque.omen} logger and otherwise ignored.
 *
 * <p>Evaluation, including Omen's listeners, runs on the thread that delivers the response, typically an event-loop
 * thread of the HTTP connector. Listeners used with {@code WebClient} must not block.
 *
 * <h2>Strict mode</h2>
 * When Omen is in strict mode and a response fails, the filter releases the response body and terminates the
 * response publisher with Omen's {@link OmenStrictModeException}, unchanged. Nothing is thrown from
 * {@link #filter(ClientRequest, ExchangeFunction)} itself; the error reaches subscribers like any other error
 * signal, for example from {@code retrieve().bodyToMono(...)} or {@code block()}.
 *
 * <p>Instances are immutable and thread-safe; one instance can be shared by several clients.
 */
public final class OmenExchangeFilterFunction implements ExchangeFilterFunction {

    private final Consumer<ResponseInfo> evaluator;
    private final AtomicBoolean failureLogged = new AtomicBoolean();

    /**
     * Creates a filter that evaluates responses with the given Omen instance.
     *
     * @param omen the configured Omen instance
     * @throws NullPointerException if {@code omen} is {@code null}
     */
    public OmenExchangeFilterFunction(Omen omen) {
        this(Objects.requireNonNull(omen, "omen")::evaluate);
    }

    /** Test seam: evaluates with an arbitrary function instead of an Omen instance. */
    OmenExchangeFilterFunction(Consumer<ResponseInfo> evaluator) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Forwards the unchanged request and evaluates each response with Omen.
     *
     * @param request the request, forwarded unchanged
     * @param next    the next exchange function in the chain
     * @return the response publisher of the rest of the chain, emitting the same response; in strict mode, a failing
     *     response is released and the publisher terminates with {@link OmenStrictModeException}
     */
    @Override
    public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
        return next.exchange(request).flatMap(response -> {
            try {
                evaluator.accept(new ResponseInfo(request.method().name(), request.url(),
                        response.statusCode().value(),
                        SpringResponses.headers(response.headers().asHttpHeaders())));
            } catch (OmenStrictModeException e) {
                return response.releaseBody().then(Mono.error(e));
            } catch (RuntimeException e) {
                SpringResponses.warnOnce(failureLogged, "WebClient", e);
            }
            return Mono.just(response);
        });
    }
}
