package ch.fasteque.omen.okhttp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.Rule;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.junit5.StartStop;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Dispatcher;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.jupiter.api.Test;

/** okhttp-adapter spec: strict-mode failures for synchronous and asynchronous calls. */
class StrictModeTest {

    @StartStop
    private final MockWebServer server = new MockWebServer();

    private static Omen strictApiWarn() {
        return Omen.builder()
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .strict()
                .build();
    }

    private static OkHttpClient client(Interceptor interceptor) {
        return new OkHttpClient.Builder().addInterceptor(interceptor).build();
    }

    private Call call(OkHttpClient client) {
        return client.newCall(new Request.Builder().url(server.url("/v1/users")).build());
    }

    private void enqueueWarn() {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());
    }

    // --- Strict-mode failure is an I/O exception

    @Test
    void synchronousCallFailsWithIoException() {
        enqueueWarn();

        Throwable thrown = catchThrowable(() -> call(client(new OmenInterceptor(strictApiWarn()))).execute());

        assertThat(thrown).isInstanceOf(OmenStrictModeIOException.class)
                .isInstanceOf(IOException.class)
                .hasCauseInstanceOf(OmenStrictModeException.class);
        OmenStrictModeIOException failure = (OmenStrictModeIOException) thrown;
        assertThat(failure.getMessage()).isEqualTo(failure.getCause().getMessage());
        assertThat(failure.notices()).singleElement().satisfies(n -> {
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.values()).containsExactly("retiring");
        });
        assertThat(failure.notices()).isEqualTo(((OmenStrictModeException) failure.getCause()).notices());
    }

    @Test
    void belowMinimumLevelPasses() throws IOException {
        Omen omen = Omen.builder()
                .rule(Rule.header("X-Api-Info").whenPresent().log(Level.INFO))
                .logging(false)
                .strict()
                .build();
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Info", "fyi").body("ok").build());

        try (Response response = call(client(new OmenInterceptor(omen))).execute()) {
            assertThat(response.body().string()).isEqualTo("ok");
        }
    }

    // --- Strict-mode failure in asynchronous calls

    /**
     * Enqueues one call on a dispatcher whose threads record uncaught exceptions; returns those exceptions once every
     * dispatcher thread has died, so an exception thrown after the callback ran is never missed.
     */
    private List<Throwable> enqueueRecordingUncaught(Interceptor interceptor, CompletableFuture<Response> result)
            throws InterruptedException {
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        List<Thread> threads = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "okhttp-test-dispatcher");
            thread.setUncaughtExceptionHandler((t, e) -> uncaught.add(e));
            threads.add(thread);
            return thread;
        });
        OkHttpClient client = new OkHttpClient.Builder()
                .dispatcher(new Dispatcher(executor))
                .addInterceptor(interceptor)
                .build();

        call(client).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                result.completeExceptionally(e);
            }

            @Override
            public void onResponse(Call call, Response response) {
                response.close();
                result.complete(response);
            }
        });

        try {
            result.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException | java.util.concurrent.TimeoutException expected) {
            // inspected by the caller
        }
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        // OkHttp calls onFailure before rethrowing a RuntimeException, and awaitTermination can return before the
        // dying worker thread runs its uncaught-exception handler. join() waits until the thread has fully died,
        // handler included.
        for (Thread thread : threads) {
            thread.join(TimeUnit.SECONDS.toMillis(10));
            assertThat(thread.isAlive()).as("dispatcher thread %s still running", thread).isFalse();
        }
        return uncaught;
    }

    @Test
    void enqueuedCallFailsThroughOnFailure() throws InterruptedException {
        enqueueWarn();
        CompletableFuture<Response> result = new CompletableFuture<>();

        List<Throwable> uncaught = enqueueRecordingUncaught(new OmenInterceptor(strictApiWarn()), result);

        assertThat(result).isCompletedExceptionally();
        Throwable failure = catchThrowable(result::join).getCause();
        assertThat(failure).isInstanceOf(OmenStrictModeIOException.class);
        assertThat(((OmenStrictModeIOException) failure).notices()).extracting(Notice::values)
                .containsExactly(List.of("retiring"));
        assertThat(uncaught).isEmpty();
    }

    @Test
    void harnessDetectsARuntimeExceptionEscapingToTheDispatcher() throws InterruptedException {
        // Control for the test above: rethrowing Omen's RuntimeException as-is is what the adapter must avoid.
        enqueueWarn();
        Omen omen = strictApiWarn();
        Interceptor naive = chain -> {
            Response response = chain.proceed(chain.request());
            response.close();
            omen.evaluate(new ch.fasteque.omen.ResponseInfo(response.request().method(),
                    response.request().url().uri(), response.code(), response.headers().toMultimap()));
            return response;
        };
        CompletableFuture<Response> result = new CompletableFuture<>();

        List<Throwable> uncaught = enqueueRecordingUncaught(naive, result);

        assertThat(result).isCompletedExceptionally();
        assertThat(catchThrowable(result::join).getCause()).isNotInstanceOf(OmenStrictModeIOException.class);
        assertThat(uncaught).singleElement().isInstanceOf(OmenStrictModeException.class);
    }

    // --- Strict-mode failure releases resources

    @Test
    void clientIsUsableAfterFailure() throws IOException {
        OkHttpClient client = client(new OmenInterceptor(strictApiWarn()));
        enqueueWarn();
        server.enqueue(new MockResponse.Builder().body("fine").build());

        assertThat(catchThrowable(() -> call(client).execute())).isInstanceOf(OmenStrictModeIOException.class);
        try (Response response = call(client).execute()) {
            assertThat(response.body().string()).isEqualTo("fine");
        }
    }

    @Test
    void responseIsClosedBeforeThrowing() {
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new OmenInterceptor(strictApiWarn()))
                .addInterceptor(chain -> {
                    Response response = chain.proceed(chain.request());
                    okhttp3.ResponseBody body = response.body();
                    return response.newBuilder().body(new okhttp3.ResponseBody() {
                        @Override
                        public okhttp3.MediaType contentType() {
                            return body.contentType();
                        }

                        @Override
                        public long contentLength() {
                            return body.contentLength();
                        }

                        @Override
                        public okio.BufferedSource source() {
                            return body.source();
                        }

                        @Override
                        public void close() {
                            closed.set(true);
                            body.close();
                        }
                    }).build();
                })
                .build();
        enqueueWarn();

        assertThat(catchThrowable(() -> call(client).execute())).isInstanceOf(OmenStrictModeIOException.class);
        assertThat(closed).isTrue();
    }

    @Test
    void strictFailureIsNotRetried() {
        OkHttpClient client = client(new OmenInterceptor(strictApiWarn()));
        assertThat(client.retryOnConnectionFailure()).isTrue();
        enqueueWarn();
        enqueueWarn();
        int before = server.getRequestCount();

        assertThat(catchThrowable(() -> call(client).execute())).isInstanceOf(OmenStrictModeIOException.class);

        assertThat(server.getRequestCount() - before).isEqualTo(1);
    }
}
