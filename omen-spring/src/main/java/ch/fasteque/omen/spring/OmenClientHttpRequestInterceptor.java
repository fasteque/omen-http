package ch.fasteque.omen.spring;

import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.ResponseInfo;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * A Spring {@link ClientHttpRequestInterceptor} that runs every response of a {@code RestTemplate} or
 * {@code RestClient} through {@link Omen#evaluate(ResponseInfo)}.
 *
 * <pre>{@code
 * OmenClientHttpRequestInterceptor omenInterceptor = new OmenClientHttpRequestInterceptor(omen);
 *
 * restTemplate.getInterceptors().add(omenInterceptor);
 *
 * RestClient restClient = RestClient.builder()
 *     .requestInterceptor(omenInterceptor)
 *     .build();
 * }</pre>
 *
 * <p>Only {@code spring-web} is needed on the classpath; WebFlux and Reactor are not.
 * {@code RestTemplate} is deprecated for removal since Spring Framework 7.1; the interceptor supports it, but new
 * code should prefer {@code RestClient}, which uses the same interceptor.
 *
 * <h2>What is evaluated</h2>
 * For each response the interceptor passes Omen the request method and URI as the client sent them, the status code,
 * and every response header (repeated headers keep all their values, in order). If the underlying HTTP library
 * follows redirects on its own, the headers are those of the final response while the URI stays the requested one,
 * because Spring does not expose the final URI. Request headers and the response body are never looked at.
 *
 * <h2>Read-only outside strict mode</h2>
 * Unless Omen is in strict mode, the interceptor forwards the request and body unchanged and returns the very
 * response it received, without reading its body. It never throws and never changes whether a call succeeds: I/O
 * failures pass through untouched (so the client still reports them as {@code ResourceAccessException}), error
 * statuses are still handled by the client's error handler or status handlers, and an unexpected failure inside the
 * adapter is logged once at WARNING on the {@code ch.fasteque.omen} logger and otherwise ignored.
 *
 * <h2>Strict mode</h2>
 * When Omen is in strict mode and a response fails, the interceptor closes the response and rethrows Omen's
 * {@link OmenStrictModeException} unchanged. {@code RestTemplate} and {@code RestClient} let it propagate as-is: it
 * is not wrapped in a {@code RestClientException}, so retry rules for I/O errors do not resend the request, and
 * tests can catch it directly. It is thrown before the client's own error handling runs.
 *
 * <p>Instances are immutable and thread-safe; one instance can be shared by several clients.
 */
public final class OmenClientHttpRequestInterceptor implements ClientHttpRequestInterceptor {

    private final Consumer<ResponseInfo> evaluator;
    private final AtomicBoolean failureLogged = new AtomicBoolean();

    /**
     * Creates an interceptor that evaluates responses with the given Omen instance.
     *
     * @param omen the configured Omen instance
     * @throws NullPointerException if {@code omen} is {@code null}
     */
    public OmenClientHttpRequestInterceptor(Omen omen) {
        this(Objects.requireNonNull(omen, "omen")::evaluate);
    }

    /** Test seam: evaluates with an arbitrary function instead of an Omen instance. */
    OmenClientHttpRequestInterceptor(Consumer<ResponseInfo> evaluator) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Executes the unchanged request, evaluates the response with Omen, and returns the same response.
     *
     * @param request   the request, forwarded unchanged
     * @param body      the request body, forwarded unchanged
     * @param execution the rest of the interceptor chain
     * @return the response returned by the rest of the chain, unchanged
     * @throws IOException            if the rest of the chain fails (passed through as-is)
     * @throws OmenStrictModeException if Omen is in strict mode and the response fails; the response is closed first
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        try {
            evaluator.accept(new ResponseInfo(request.getMethod().name(), request.getURI(),
                    response.getStatusCode().value(), SpringResponses.headers(response.getHeaders())));
        } catch (OmenStrictModeException e) {
            response.close();
            throw e;
        } catch (IOException | RuntimeException e) {
            SpringResponses.warnOnce(failureLogged, "RestTemplate/RestClient", e);
        }
        return response;
    }
}
