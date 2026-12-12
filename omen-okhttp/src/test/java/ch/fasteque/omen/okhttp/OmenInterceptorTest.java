package ch.fasteque.omen.okhttp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.Presets;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import mockwebserver3.SocketEffect;
import mockwebserver3.junit5.StartStop;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.Buffer;
import org.junit.jupiter.api.Test;

/** okhttp-adapter spec: evaluation, header fidelity, chain position and the read-only guarantee. */
class OmenInterceptorTest {

    @StartStop
    private final MockWebServer server = new MockWebServer();

    private final List<Notice> notices = new CopyOnWriteArrayList<>();

    private Omen.Builder omen() {
        return Omen.builder()
                .clock(Clock.fixed(Instant.parse("2026-11-22T00:00:00Z"), ZoneOffset.UTC))
                .logging(false)
                .listener(notices::add);
    }

    private Omen apiWarn() {
        return omen().rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).always()).build();
    }

    private OkHttpClient client(Omen omen) {
        return new OkHttpClient.Builder().addInterceptor(new OmenInterceptor(omen)).build();
    }

    private static Response get(OkHttpClient client, okhttp3.HttpUrl url) throws IOException {
        return client.newCall(new Request.Builder().url(url).build()).execute();
    }

    // --- Every response is evaluated

    @Test
    void matchingHeaderProducesANotice() throws IOException {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());

        try (Response response = get(client(apiWarn()), server.url("/v1/users/42"))) {
            assertThat(response.code()).isEqualTo(200);
        }

        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.method()).isEqualTo("GET");
            assertThat(n.uri()).isEqualTo(server.url("/v1/users/42").uri());
            assertThat(n.status()).isEqualTo(200);
            assertThat(n.values()).containsExactly("retiring");
        });
    }

    @Test
    void nonSuccessResponsesAreEvaluated() throws IOException {
        server.enqueue(new MockResponse.Builder().code(404).addHeader("X-Api-Warn", "retiring").build());

        try (Response response = get(client(apiWarn()), server.url("/missing"))) {
            assertThat(response.code()).isEqualTo(404);
        }

        assertThat(notices).singleElement().extracting(Notice::status).isEqualTo(404);
    }

    @Test
    void noMatchingHeaderEmitsNothing() throws IOException {
        server.enqueue(new MockResponse.Builder().body("plain").build());

        try (Response response = get(client(apiWarn()), server.url("/"))) {
            assertThat(response.body().string()).isEqualTo("plain");
        }

        assertThat(notices).isEmpty();
    }

    // --- Header fidelity

    @Test
    void repeatedHeaderKeepsEveryValueInOrder() throws IOException {
        Omen omen = omen().rule(Rule.header("X-Flag").whenEquals("on").log(Level.WARN)).build();
        server.enqueue(new MockResponse.Builder().addHeader("X-Flag", "off").addHeader("X-Flag", "on").build());

        get(client(omen), server.url("/")).close();

        assertThat(notices).singleElement().extracting(Notice::values).isEqualTo(List.of("off", "on"));
    }

    @Test
    void valueWithCommasIsKeptWhole() throws IOException {
        Omen omen = omen().preset(Presets.deprecation()).build();
        server.enqueue(new MockResponse.Builder()
                .addHeader("Sunset", "Sat, 31 Dec 2050 23:59:59 GMT")
                .addHeader("Deprecation", "@1688169599")
                .build());

        get(client(omen), server.url("/v1/users")).close();

        assertThat(notices).singleElement().satisfies(n ->
                assertThat(n.attributes()).containsEntry("sunset", "2050-12-31T23:59:59Z"));
    }

    // --- Position in the interceptor chain

    private void enqueueRedirect() {
        server.enqueue(new MockResponse.Builder().code(301)
                .addHeader("Location", "/new").addHeader("X-Api-Warn", "old").build());
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "new").body("moved").build());
    }

    @Test
    void redirectAsApplicationInterceptorEvaluatesOnlyTheFinalResponse() throws IOException {
        enqueueRedirect();

        get(client(apiWarn()), server.url("/old")).close();

        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.uri()).isEqualTo(server.url("/new").uri());
            assertThat(n.status()).isEqualTo(200);
        });
    }

    @Test
    void redirectAsNetworkInterceptorEvaluatesEveryHop() throws IOException {
        enqueueRedirect();
        OkHttpClient client = new OkHttpClient.Builder()
                .addNetworkInterceptor(new OmenInterceptor(apiWarn())).build();

        get(client, server.url("/old")).close();

        assertThat(notices).extracting(Notice::uri)
                .containsExactly(server.url("/old").uri(), server.url("/new").uri());
        assertThat(notices).extracting(Notice::status).containsExactly(301, 200);
    }

    // --- Response passes through unchanged

    @Test
    void returnsTheSameResponseInstance() throws IOException {
        AtomicReference<Response> fromInner = new AtomicReference<>();
        AtomicReference<Response> fromAdapter = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Response r = chain.proceed(chain.request());
                    fromAdapter.set(r);
                    return r;
                })
                .addInterceptor(new OmenInterceptor(apiWarn()))
                .addInterceptor(chain -> {
                    Response r = chain.proceed(chain.request());
                    fromInner.set(r);
                    return r;
                })
                .build();
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());

        get(client, server.url("/")).close();

        assertThat(notices).hasSize(1);
        assertThat(fromAdapter.get()).isNotNull().isSameAs(fromInner.get());
    }

    @Test
    void bodyIsStillReadableInFull() throws IOException {
        byte[] body = new byte[1024 * 1024];
        new Random(42).nextBytes(body);
        server.enqueue(new MockResponse.Builder()
                .addHeader("X-Api-Warn", "retiring").body(new Buffer().write(body)).build());

        byte[] received;
        try (Response response = get(client(apiWarn()), server.url("/big"))) {
            received = response.body().bytes();
        }

        assertThat(notices).hasSize(1);
        assertThat(received).isEqualTo(body);
    }

    // --- Request passes through unchanged

    @Test
    void serverSeesAnIdenticalRequest() throws Exception {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").build());
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").build());
        Request request = new Request.Builder()
                .url(server.url("/v1/orders?expand=items"))
                .header("X-Custom", "value")
                .addHeader("Accept", "application/json")
                .post(RequestBody.create("{\"id\":1}", MediaType.get("application/json")))
                .build();

        client(apiWarn()).newCall(request).execute().close();
        new OkHttpClient().newCall(request).execute().close();
        RecordedRequest withAdapter = server.takeRequest();
        RecordedRequest without = server.takeRequest();

        assertThat(notices).hasSize(1);
        assertThat(withAdapter.getMethod()).isEqualTo(without.getMethod()).isEqualTo("POST");
        assertThat(withAdapter.getTarget()).isEqualTo(without.getTarget()).isEqualTo("/v1/orders?expand=items");
        assertThat(withAdapter.getHeaders()).isEqualTo(without.getHeaders());
        assertThat(withAdapter.getBody()).isEqualTo(without.getBody());
        assertThat(withAdapter.getBody().utf8()).isEqualTo("{\"id\":1}");
    }

    // --- Call outcome unchanged outside strict mode

    @Test
    void throwingListenerDoesNotFailTheCall() throws IOException {
        Omen omen = omen()
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .listener(notice -> {
                    throw new IllegalStateException("listener bug");
                })
                .build();
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());

        try (Response response = get(client(omen), server.url("/"))) {
            assertThat(response.body().string()).isEqualTo("ok");
        }
        assertThat(notices).hasSize(1);
    }

    @Test
    void internalFailureIsContainedAndLoggedOnce() throws IOException {
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger("ch.fasteque.omen");
        boolean useParent = logger.getUseParentHandlers();
        logger.addHandler(handler);
        logger.setUseParentHandlers(false);
        try {
            OkHttpClient client = new OkHttpClient.Builder()
                    .addInterceptor(new OmenInterceptor(info -> {
                        throw new IllegalStateException("adapter bug");
                    }))
                    .build();
            server.enqueue(new MockResponse.Builder().body("one").build());
            server.enqueue(new MockResponse.Builder().body("two").build());

            try (Response first = get(client, server.url("/"))) {
                assertThat(first.body().string()).isEqualTo("one");
            }
            try (Response second = get(client, server.url("/"))) {
                assertThat(second.body().string()).isEqualTo("two");
            }
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(useParent);
        }

        assertThat(records).singleElement().satisfies(r -> {
            assertThat(r.getLevel()).isEqualTo(java.util.logging.Level.WARNING);
            assertThat(r.getThrown()).hasMessage("adapter bug");
        });
    }

    @Test
    void networkFailurePropagatesAsIs() {
        OkHttpClient plain = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        OkHttpClient withAdapter = plain.newBuilder().addInterceptor(new OmenInterceptor(apiWarn())).build();
        server.enqueue(new MockResponse.Builder().onResponseStart(new SocketEffect.CloseSocket()).build());
        server.enqueue(new MockResponse.Builder().onResponseStart(new SocketEffect.CloseSocket()).build());

        Throwable expected = catchThrowable(() -> get(plain, server.url("/")));
        Throwable actual = catchThrowable(() -> get(withAdapter, server.url("/")));

        assertThat(expected).isInstanceOf(IOException.class);
        assertThat(actual).isNotInstanceOf(OmenStrictModeIOException.class).hasSameClassAs(expected);
        assertThat(notices).isEmpty();
    }
}
