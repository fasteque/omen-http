package ch.fasteque.omen.okhttp;

import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.ResponseInfo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import okhttp3.Headers;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * An OkHttp {@link Interceptor} that runs every response through {@link Omen#evaluate(ResponseInfo)}.
 *
 * <pre>{@code
 * Omen omen = Omen.builder().preset(Presets.deprecation()).build();
 * OkHttpClient client = new OkHttpClient.Builder()
 *     .addInterceptor(new OmenInterceptor(omen))
 *     .build();
 * }</pre>
 *
 * <p>Because Retrofit and most OpenAPI-generated Java and Kotlin clients run on OkHttp, adding the interceptor to
 * their {@code OkHttpClient} is enough to cover them.
 *
 * <h2>What is evaluated</h2>
 * For each response the interceptor passes Omen the method and URL of the request that produced that response, the
 * status code, and every response header (repeated headers keep all their values, in order). Request headers and
 * the response body are never looked at.
 *
 * <h2>Application or network interceptor</h2>
 * <ul>
 *   <li>With {@code addInterceptor} (application interceptor, recommended) Omen sees each call's final response
 *       once: after redirects, with the final URL, and also for responses served from OkHttp's cache.</li>
 *   <li>With {@code addNetworkInterceptor} Omen sees every network response, including each redirect hop, but not
 *       cache hits.</li>
 * </ul>
 *
 * <h2>Read-only outside strict mode</h2>
 * Unless Omen is in strict mode, the interceptor forwards the request unchanged and returns the very response it
 * received, without reading or buffering its body. It never throws and never changes whether a call succeeds:
 * I/O failures from the rest of the chain pass through untouched, and an unexpected failure inside the adapter is
 * logged once at WARNING on the {@code ch.fasteque.omen} logger and otherwise ignored.
 *
 * <h2>Strict mode</h2>
 * When Omen is in strict mode and a response fails, the interceptor closes the response and throws
 * {@link OmenStrictModeIOException}. As an {@link IOException}, OkHttp handles it like any I/O failure:
 * {@code execute()} throws it and an enqueued call receives it in {@code Callback.onFailure}, without an uncaught
 * exception on the dispatcher's threads. Install the interceptor as an application interceptor when using strict
 * mode: as a network interceptor, OkHttp may treat the failure as a connection problem and resend the request on
 * another route.
 *
 * <p>Instances are immutable and thread-safe; one instance can be shared by several clients.
 */
public final class OmenInterceptor implements Interceptor {

    private static final System.Logger LOGGER = System.getLogger("ch.fasteque.omen");

    private final Consumer<ResponseInfo> evaluator;
    private final AtomicBoolean failureLogged = new AtomicBoolean();

    /**
     * Creates an interceptor that evaluates responses with the given Omen instance.
     *
     * @param omen the configured Omen instance
     * @throws NullPointerException if {@code omen} is {@code null}
     */
    public OmenInterceptor(Omen omen) {
        this(Objects.requireNonNull(omen, "omen")::evaluate);
    }

    /** Test seam: evaluates with an arbitrary function instead of an Omen instance. */
    OmenInterceptor(Consumer<ResponseInfo> evaluator) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Proceeds with the unchanged request, evaluates the response with Omen, and returns the same response.
     *
     * @param chain the interceptor chain
     * @return the response returned by the rest of the chain, unchanged
     * @throws IOException if the rest of the chain fails (passed through as-is), or an
     *     {@link OmenStrictModeIOException} if Omen is in strict mode and the response fails
     */
    @Override
    public Response intercept(Chain chain) throws IOException {
        Response response = chain.proceed(chain.request());
        try {
            evaluator.accept(toResponseInfo(response));
        } catch (OmenStrictModeException e) {
            response.close();
            throw new OmenStrictModeIOException(e);
        } catch (RuntimeException e) {
            if (failureLogged.compareAndSet(false, true)) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "Omen could not evaluate an OkHttp response; the call continues unaffected", e);
            }
        }
        return response;
    }

    private static ResponseInfo toResponseInfo(Response response) {
        Request request = response.request();
        Headers headers = response.headers();
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            map.computeIfAbsent(headers.name(i), name -> new ArrayList<>()).add(headers.value(i));
        }
        return new ResponseInfo(request.method(), request.url().uri(), response.code(), map);
    }
}
