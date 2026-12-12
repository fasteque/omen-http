package ch.fasteque.omen.spring;

import static ch.fasteque.omen.spring.TestSupport.JSON;
import static ch.fasteque.omen.spring.TestSupport.apiWarn;
import static ch.fasteque.omen.spring.TestSupport.omen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.Presets;
import java.net.URI;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.LogRecord;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import mockwebserver3.SocketEffect;
import mockwebserver3.junit5.StartStop;
import okio.Buffer;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.ClientResponseWrapper;
import reactor.core.publisher.Mono;

/** spring-adapter spec, WebClient: JDK HTTP client connector against OkHttp MockWebServer. */
class ReactiveAdapterTest {

    @StartStop
    private final MockWebServer server = new MockWebServer();

    private final List<Notice> notices = new CopyOnWriteArrayList<>();

    private static WebClient webClient(ExchangeFilterFunction... filters) {
        WebClient.Builder builder = WebClient.builder()
                .clientConnector(new JdkClientHttpConnector())
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024));
        for (ExchangeFilterFunction filter : filters) {
            builder.filter(filter);
        }
        return builder.build();
    }

    private URI url(String path) {
        return server.url(path).uri();
    }

    private String get(WebClient client, String path) {
        return client.get().uri(url(path)).retrieve().bodyToMono(String.class).block();
    }

    private void enqueueWarn() {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());
    }

    // --- WebClient evaluates every response

    @Test
    void webClientNotice() {
        enqueueWarn();

        assertThat(get(webClient(new OmenExchangeFilterFunction(apiWarn(notices))), "/v1/users/42"))
                .isEqualTo("ok");

        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.method()).isEqualTo("GET");
            assertThat(n.uri()).isEqualTo(url("/v1/users/42"));
            assertThat(n.status()).isEqualTo(200);
            assertThat(n.values()).containsExactly("retiring");
        });
    }

    @Test
    void eachSubscriptionIsOneExchange() {
        enqueueWarn();
        enqueueWarn();
        Mono<?> call = webClient(new OmenExchangeFilterFunction(apiWarn(notices)))
                .get().uri(url("/v1/users")).retrieve().toBodilessEntity();

        call.block();
        call.block();

        assertThat(server.getRequestCount()).isEqualTo(2);
        assertThat(notices).hasSize(2);
    }

    // --- Header fidelity

    @Test
    void repeatedHeaderKeepsEveryValueInOrder() {
        Omen omen = omen(notices).rule(Rule.header("X-Flag").whenEquals("on").log(Level.WARN)).build();
        server.enqueue(new MockResponse.Builder().addHeader("X-Flag", "off").addHeader("X-Flag", "on").build());

        webClient(new OmenExchangeFilterFunction(omen)).get().uri(url("/")).retrieve().toBodilessEntity().block();

        assertThat(notices).singleElement().extracting(Notice::values).isEqualTo(List.of("off", "on"));
    }

    @Test
    void valueWithCommasIsKeptWhole() {
        Omen omen = omen(notices).preset(Presets.deprecation()).build();
        server.enqueue(new MockResponse.Builder()
                .addHeader("Sunset", "Sat, 31 Dec 2050 23:59:59 GMT")
                .addHeader("Deprecation", "@1688169599")
                .build());

        webClient(new OmenExchangeFilterFunction(omen)).get().uri(url("/v1/users"))
                .retrieve().toBodilessEntity().block();

        assertThat(notices).singleElement().satisfies(n ->
                assertThat(n.attributes()).containsEntry("sunset", "2050-12-31T23:59:59Z"));
    }

    // --- Response passes through unchanged

    @Test
    void returnsTheSameResponseInstance() {
        AtomicReference<ClientResponse> fromInner = new AtomicReference<>();
        AtomicReference<ClientResponse> fromAdapter = new AtomicReference<>();
        WebClient client = webClient(
                (request, next) -> next.exchange(request).doOnNext(fromAdapter::set),
                new OmenExchangeFilterFunction(apiWarn(notices)),
                (request, next) -> next.exchange(request).doOnNext(fromInner::set));
        enqueueWarn();

        assertThat(get(client, "/")).isEqualTo("ok");

        assertThat(notices).hasSize(1);
        assertThat(fromAdapter.get()).isNotNull().isSameAs(fromInner.get());
    }

    @Test
    void bodyIsStillReadableInFull() {
        byte[] body = new byte[1024 * 1024];
        new Random(42).nextBytes(body);
        server.enqueue(new MockResponse.Builder()
                .addHeader("X-Api-Warn", "retiring").body(new Buffer().write(body)).build());

        byte[] received = webClient(new OmenExchangeFilterFunction(apiWarn(notices)))
                .get().uri(url("/big")).retrieve().bodyToMono(byte[].class).block();

        assertThat(notices).hasSize(1);
        assertThat(received).isEqualTo(body);
    }

    // --- Request passes through unchanged

    private RecordedRequest postOrder(WebClient client) throws InterruptedException {
        enqueueWarn();
        client.post().uri(url("/v1/orders?expand=items"))
                .header("X-Custom", "value")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(JSON)
                .retrieve().toBodilessEntity().block();
        return server.takeRequest();
    }

    @Test
    void serverSeesAnIdenticalRequest() throws InterruptedException {
        RecordedRequest with = postOrder(webClient(new OmenExchangeFilterFunction(apiWarn(notices))));
        RecordedRequest without = postOrder(webClient());

        assertThat(notices).hasSize(1);
        assertThat(with.getMethod()).isEqualTo(without.getMethod()).isEqualTo("POST");
        assertThat(with.getTarget()).isEqualTo(without.getTarget()).isEqualTo("/v1/orders?expand=items");
        assertThat(with.getHeaders()).isEqualTo(without.getHeaders());
        assertThat(with.getBody()).isEqualTo(without.getBody());
        assertThat(with.getBody().utf8()).isEqualTo(JSON);
    }

    // --- Call outcome unchanged outside strict mode

    @Test
    void throwingListenerDoesNotFailTheCall() {
        Omen omen = omen(notices)
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .listener(notice -> {
                    throw new IllegalStateException("listener bug");
                })
                .build();
        enqueueWarn();

        assertThat(get(webClient(new OmenExchangeFilterFunction(omen)), "/")).isEqualTo("ok");
        assertThat(notices).hasSize(1);
    }

    @Test
    void internalFailureIsContainedAndLoggedOnce() throws Exception {
        WebClient client = webClient(new OmenExchangeFilterFunction(info -> {
            throw new IllegalStateException("adapter bug");
        }));
        server.enqueue(new MockResponse.Builder().body("one").build());
        server.enqueue(new MockResponse.Builder().body("two").build());

        List<LogRecord> records = TestSupport.captureOmenLog(() -> {
            assertThat(get(client, "/one")).isEqualTo("one");
            assertThat(get(client, "/two")).isEqualTo("two");
        });

        assertThat(records).singleElement().satisfies(r -> {
            assertThat(r.getLevel()).isEqualTo(java.util.logging.Level.WARNING);
            assertThat(r.getThrown()).hasMessage("adapter bug");
        });
    }

    @Test
    void ioFailurePropagatesAsIs() {
        // Several failing responses queued: the JDK client may retry an idempotent request once.
        for (int i = 0; i < 4; i++) {
            server.enqueue(new MockResponse.Builder().onResponseStart(new SocketEffect.CloseSocket()).build());
        }

        Throwable expected = catchThrowable(() -> get(webClient(), "/"));
        Throwable actual = catchThrowable(() -> get(webClient(new OmenExchangeFilterFunction(apiWarn(notices))), "/"));

        assertThat(expected).isNotNull();
        assertThat(actual).hasSameClassAs(expected).isNotInstanceOf(OmenStrictModeException.class);
        assertThat(notices).isEmpty();
    }

    // --- Strict-mode failure in WebClient

    @Test
    void webClientCallErrorsWithOmensException() {
        AtomicBoolean released = new AtomicBoolean();
        AtomicInteger emitted = new AtomicInteger();
        WebClient client = webClient(
                new OmenExchangeFilterFunction(TestSupport.strictApiWarn()),
                (request, next) -> next.exchange(request).map(response -> new ClientResponseWrapper(response) {
                    @Override
                    public Mono<Void> releaseBody() {
                        released.set(true);
                        return super.releaseBody();
                    }
                }));
        enqueueWarn();

        Throwable thrown = catchThrowable(() -> client.get().uri(url("/v1/users")).retrieve()
                .bodyToMono(String.class).doOnNext(body -> emitted.incrementAndGet()).block());

        assertThat(thrown).isExactlyInstanceOf(OmenStrictModeException.class);
        assertThat(((OmenStrictModeException) thrown).notices()).singleElement().satisfies(n -> {
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.values()).containsExactly("retiring");
        });
        assertThat(emitted).hasValue(0);
        assertThat(released).isTrue();
    }

    @Test
    void clientIsUsableAfterFailure() {
        WebClient client = webClient(new OmenExchangeFilterFunction(TestSupport.strictApiWarn()));
        enqueueWarn();
        server.enqueue(new MockResponse.Builder().body("fine").build());

        assertThat(catchThrowable(() -> get(client, "/"))).isInstanceOf(OmenStrictModeException.class);
        assertThat(get(client, "/")).isEqualTo("fine");
    }

    @Test
    void belowMinimumLevelPasses() {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Info", "fyi").body("ok").build());

        assertThat(get(webClient(new OmenExchangeFilterFunction(TestSupport.strictInfoOnly())), "/"))
                .isEqualTo("ok");
    }
}
