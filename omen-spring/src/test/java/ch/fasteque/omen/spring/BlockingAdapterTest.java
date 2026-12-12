package ch.fasteque.omen.spring;

import static ch.fasteque.omen.spring.TestSupport.JSON;
import static ch.fasteque.omen.spring.TestSupport.apiWarn;
import static ch.fasteque.omen.spring.TestSupport.omen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.Rule;
import ch.fasteque.omen.preset.Presets;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * spring-adapter spec, blocking clients: RestTemplate and RestClient with MockRestServiceServer.
 *
 * <p>RestTemplate is deprecated for removal since Spring Framework 7.1 but still supported by the adapter.
 */
@SuppressWarnings("removal")
class BlockingAdapterTest {

    private static final String BASE = "https://api.example.com";

    private final List<Notice> notices = new CopyOnWriteArrayList<>();

    private static RestTemplate restTemplate(ClientHttpRequestInterceptor... interceptors) {
        RestTemplate template = new RestTemplate();
        template.getInterceptors().addAll(List.of(interceptors));
        return template;
    }

    // --- Blocking clients evaluate every response

    @Test
    void restTemplateNotice() {
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo(BASE + "/v1/users/42"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        assertThat(template.getForObject(BASE + "/v1/users/42", String.class)).isEqualTo("ok");

        server.verify();
        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.method()).isEqualTo("GET");
            assertThat(n.uri()).isEqualTo(URI.create(BASE + "/v1/users/42"));
            assertThat(n.status()).isEqualTo(200);
            assertThat(n.values()).containsExactly("retiring");
        });
    }

    @Test
    void restClientNotice() {
        RestClient.Builder builder = RestClient.builder()
                .requestInterceptor(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE + "/v1/orders")).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED).header("X-Api-Warn", "retiring"));

        builder.build().post().uri(BASE + "/v1/orders").body("order").retrieve().toBodilessEntity();

        server.verify();
        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.method()).isEqualTo("POST");
            assertThat(n.status()).isEqualTo(201);
        });
    }

    @Test
    void errorStatusIsEvaluatedAndClientBehaviourKept() {
        RestTemplate plain = restTemplate();
        RestTemplate withAdapter = restTemplate(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        for (RestTemplate template : List.of(plain, withAdapter)) {
            MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/missing"))
                    .andRespond(withResourceNotFound().header("X-Api-Warn", "retiring"));
        }

        Throwable expected = catchThrowable(() -> plain.getForObject(BASE + "/missing", String.class));
        Throwable actual = catchThrowable(() -> withAdapter.getForObject(BASE + "/missing", String.class));

        assertThat(expected).isNotNull();
        assertThat(actual).hasSameClassAs(expected).hasMessage(expected.getMessage());
        assertThat(notices).singleElement().extracting(Notice::status).isEqualTo(404);
    }

    // --- Header fidelity

    @Test
    void repeatedHeaderKeepsEveryValueInOrder() {
        Omen omen = omen(notices).rule(Rule.header("X-Flag").whenEquals("on").log(Level.WARN)).build();
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(omen));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/"))
                .andRespond(withSuccess().header("X-Flag", "off", "on"));

        template.getForObject(BASE + "/", String.class);

        assertThat(notices).singleElement().extracting(Notice::values).isEqualTo(List.of("off", "on"));
    }

    @Test
    void valueWithCommasIsKeptWhole() {
        Omen omen = omen(notices).preset(Presets.deprecation()).build();
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(omen));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/v1/users"))
                .andRespond(withSuccess()
                        .header("Sunset", "Sat, 31 Dec 2050 23:59:59 GMT")
                        .header("Deprecation", "@1688169599"));

        template.getForObject(BASE + "/v1/users", String.class);

        assertThat(notices).singleElement().satisfies(n ->
                assertThat(n.attributes()).containsEntry("sunset", "2050-12-31T23:59:59Z"));
    }

    // --- Response passes through unchanged

    @Test
    void returnsTheSameResponseInstance() {
        AtomicReference<ClientHttpResponse> fromInner = new AtomicReference<>();
        AtomicReference<ClientHttpResponse> fromAdapter = new AtomicReference<>();
        RestTemplate template = restTemplate(
                (request, body, execution) -> {
                    ClientHttpResponse r = execution.execute(request, body);
                    fromAdapter.set(r);
                    return r;
                },
                new OmenClientHttpRequestInterceptor(apiWarn(notices)),
                (request, body, execution) -> {
                    ClientHttpResponse r = execution.execute(request, body);
                    fromInner.set(r);
                    return r;
                });
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        template.getForObject(BASE + "/", String.class);

        assertThat(notices).hasSize(1);
        assertThat(fromAdapter.get()).isNotNull().isSameAs(fromInner.get());
    }

    @Test
    void bodyIsStillReadableInFull() {
        byte[] body = new byte[1024 * 1024];
        new Random(42).nextBytes(body);
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/big"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_OCTET_STREAM).header("X-Api-Warn", "retiring"));

        byte[] received = template.getForObject(BASE + "/big", byte[].class);

        assertThat(notices).hasSize(1);
        assertThat(received).isEqualTo(body);
    }

    // --- Request passes through unchanged

    /** Sends the same POST through a RestClient, with or without the adapter; returns the headers the server saw. */
    private HttpHeaders postOrder(boolean withAdapter) {
        RestClient.Builder builder = RestClient.builder();
        if (withAdapter) {
            builder.requestInterceptor(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        }
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<HttpHeaders> seen = new AtomicReference<>();
        server.expect(requestTo(BASE + "/v1/orders?expand=items"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Custom", "value"))
                .andExpect(header("Accept", "application/json"))
                .andExpect(content().string(JSON))
                .andExpect(request -> seen.set(HttpHeaders.copyOf(request.getHeaders())))
                .andRespond(withSuccess().header("X-Api-Warn", "retiring"));

        builder.build().post().uri(BASE + "/v1/orders?expand=items")
                .header("X-Custom", "value")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(JSON)
                .retrieve().toBodilessEntity();

        server.verify();
        return seen.get();
    }

    @Test
    void serverSeesAnIdenticalRequest() {
        HttpHeaders with = postOrder(true);
        HttpHeaders without = postOrder(false);

        assertThat(notices).hasSize(1);
        assertThat(with.headerSet()).isEqualTo(without.headerSet());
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
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(omen));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        assertThat(template.getForObject(BASE + "/", String.class)).isEqualTo("ok");
        assertThat(notices).hasSize(1);
    }

    @Test
    void internalFailureIsContainedAndLoggedOnce() throws Exception {
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(info -> {
            throw new IllegalStateException("adapter bug");
        }));
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo(BASE + "/one")).andRespond(withSuccess("one", MediaType.TEXT_PLAIN));
        server.expect(requestTo(BASE + "/two")).andRespond(withSuccess("two", MediaType.TEXT_PLAIN));

        List<LogRecord> records = TestSupport.captureOmenLog(() -> {
            assertThat(template.getForObject(BASE + "/one", String.class)).isEqualTo("one");
            assertThat(template.getForObject(BASE + "/two", String.class)).isEqualTo("two");
        });

        assertThat(records).singleElement().satisfies(r -> {
            assertThat(r.getLevel()).isEqualTo(java.util.logging.Level.WARNING);
            assertThat(r.getThrown()).hasMessage("adapter bug");
        });
    }

    @Test
    void ioFailurePropagatesAsIs() {
        RestTemplate plain = restTemplate();
        RestTemplate withAdapter = restTemplate(new OmenClientHttpRequestInterceptor(apiWarn(notices)));
        for (RestTemplate template : List.of(plain, withAdapter)) {
            MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/"))
                    .andRespond(withException(new SocketTimeoutException("boom")));
        }

        Throwable expected = catchThrowable(() -> plain.getForObject(BASE + "/", String.class));
        Throwable actual = catchThrowable(() -> withAdapter.getForObject(BASE + "/", String.class));

        assertThat(expected).isInstanceOf(RestClientException.class);
        assertThat(actual).hasSameClassAs(expected).hasRootCauseInstanceOf(SocketTimeoutException.class);
        assertThat(notices).isEmpty();
    }

    // --- Strict-mode failure in blocking clients

    /** Delegating response that records {@code close()}. */
    private static final class RecordingResponse implements ClientHttpResponse {
        private final ClientHttpResponse delegate;
        private final AtomicBoolean closed;

        RecordingResponse(ClientHttpResponse delegate, AtomicBoolean closed) {
            this.delegate = delegate;
            this.closed = closed;
        }

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public void close() {
            closed.set(true);
            delegate.close();
        }

        @Override
        public InputStream getBody() throws IOException {
            return delegate.getBody();
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }
    }

    @Test
    void restTemplateFailsWithOmensException() {
        AtomicBoolean closed = new AtomicBoolean();
        RestTemplate template = restTemplate(
                new OmenClientHttpRequestInterceptor(TestSupport.strictApiWarn()),
                (request, body, execution) -> new RecordingResponse(execution.execute(request, body), closed));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/v1/users"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        Throwable thrown = catchThrowable(() -> template.getForObject(BASE + "/v1/users", String.class));

        assertThat(thrown).isExactlyInstanceOf(OmenStrictModeException.class);
        assertThat(((OmenStrictModeException) thrown).notices()).singleElement().satisfies(n -> {
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.values()).containsExactly("retiring");
        });
        assertThat(closed).isTrue();
    }

    @Test
    void restClientFailsWithOmensException() {
        RestClient.Builder builder = RestClient.builder()
                .requestInterceptor(new OmenClientHttpRequestInterceptor(TestSupport.strictApiWarn()));
        MockRestServiceServer.bindTo(builder).build().expect(requestTo(BASE + "/v1/users"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        Throwable thrown = catchThrowable(() ->
                builder.build().get().uri(BASE + "/v1/users").retrieve().body(String.class));

        assertThat(thrown).isExactlyInstanceOf(OmenStrictModeException.class)
                .isNotInstanceOf(RestClientException.class);
    }

    @Test
    void belowMinimumLevelPasses() {
        RestTemplate template = restTemplate(new OmenClientHttpRequestInterceptor(TestSupport.strictInfoOnly()));
        MockRestServiceServer.bindTo(template).build().expect(requestTo(BASE + "/"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Info", "fyi"));

        assertThat(template.getForObject(BASE + "/", String.class)).isEqualTo("ok");
    }
}
