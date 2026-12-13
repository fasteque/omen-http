package ch.fasteque.omen.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.OmenStrictModeException;
import ch.fasteque.omen.Rule;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/** spring-boot-starter spec: client builders carry Omen; calls unchanged outside strict mode; global switch. */
@SuppressWarnings("removal") // RestTemplate and RestTemplateBuilder are deprecated for removal, still supported
class ClientBuildersTest {

    private static final String[] WARN_RULE = {
            "omen.rules.api-warn.header=X-Api-Warn",
            "omen.rules.api-warn.branches[0].present=true",
            "omen.rules.api-warn.branches[0].level=warn",
            "omen.rules.api-warn.branches[0].once=false"};

    private final MockWebServer server = new MockWebServer();
    private final List<Notice> notices = new CopyOnWriteArrayList<>();

    private final ApplicationContextRunner clients = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class,
                    RestTemplateAutoConfiguration.class, WebClientAutoConfiguration.class));
    private final ApplicationContextRunner runner = clients
            .withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class))
            .withBean(NoticeListener.class, () -> notices::add)
            .withPropertyValues(WARN_RULE);

    @BeforeEach
    void start() throws IOException {
        server.start();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void enqueueWarn() {
        server.enqueue(new MockResponse.Builder().addHeader("X-Api-Warn", "retiring").body("ok").build());
    }

    private String url() {
        return server.url("/").toString();
    }

    @Test
    void restClient() {
        enqueueWarn();
        runner.run(context -> {
            RestClient client = context.getBean(RestClient.Builder.class).baseUrl(url()).build();
            assertThat(client.get().uri("/v1/users/42").retrieve().body(String.class)).isEqualTo("ok");
        });
        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.level()).isEqualTo(Level.WARN);
            assertThat(n.uri().getPath()).isEqualTo("/v1/users/42");
        });
    }

    @Test
    void restTemplate() {
        enqueueWarn();
        runner.run(context -> {
            org.springframework.web.client.RestTemplate template =
                    context.getBean(RestTemplateBuilder.class).rootUri(url()).build();
            assertThat(template.getForObject("/v1/users/42", String.class)).isEqualTo("ok");
        });
        assertThat(notices).singleElement().satisfies(n -> assertThat(n.level()).isEqualTo(Level.WARN));
    }

    @Test
    void webClient() {
        enqueueWarn();
        runner.run(context -> {
            WebClient client = context.getBean(WebClient.Builder.class)
                    .clientConnector(new JdkClientHttpConnector()).baseUrl(url()).build();
            assertThat(client.get().uri("/v1/users/42").retrieve().bodyToMono(String.class).block()).isEqualTo("ok");
        });
        assertThat(notices).singleElement().satisfies(n -> assertThat(n.level()).isEqualTo(Level.WARN));
    }

    @Test
    void oneInterceptorPerBuiltClient() {
        for (int i = 0; i < 4; i++) {
            enqueueWarn();
        }
        runner.run(context -> {
            RestClient.Builder builder = context.getBean(RestClient.Builder.class).baseUrl(url());
            RestClient first = builder.build();
            RestClient second = builder.build();
            RestClient fromAnotherBuilder = context.getBean(RestClient.Builder.class).baseUrl(url()).build();
            for (RestClient client : List.of(first, second, fromAnotherBuilder, first)) {
                int before = notices.size();
                client.get().uri("/v1/users").retrieve().toBodilessEntity();
                assertThat(notices.size() - before).isEqualTo(1);
            }
        });
    }

    @Test
    void userInstanceAppliedToClients() {
        enqueueWarn();
        clients.withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class))
                .withUserConfiguration(UserOmen.class).run(context -> {
                    context.getBean(RestClient.Builder.class).baseUrl(url()).build()
                            .get().uri("/v1/users").retrieve().toBodilessEntity();
                    assertThat(context.getBean(UserOmen.class).received).singleElement()
                            .satisfies(n -> assertThat(n.level()).isEqualTo(Level.WARN));
                });
    }

    @Test
    void disabledWithAUserOmenBean() {
        enqueueWarn();
        clients.withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class))
                .withUserConfiguration(UserOmen.class).withPropertyValues("omen.enabled=false").run(context -> {
                    context.getBean(RestClient.Builder.class).baseUrl(url()).build()
                            .get().uri("/v1/users").retrieve().toBodilessEntity();
                    assertThat(context.getBean(UserOmen.class).received).isEmpty();
                });
    }

    @Test
    void disabled() {
        enqueueWarn();
        runner.withPropertyValues("omen.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(Omen.class);
            context.getBean(RestClient.Builder.class).baseUrl(url()).build()
                    .get().uri("/v1/users").retrieve().toBodilessEntity();
        });
        assertThat(notices).isEmpty();
    }

    @Test
    void clientsBuiltByHandAreUntouched() {
        enqueueWarn();
        runner.run(context -> RestClient.create(url()).get().uri("/v1/users").retrieve().toBodilessEntity());
        assertThat(notices).isEmpty();
    }

    @Test
    void strictModeFailsTheCall() {
        server.enqueue(new MockResponse.Builder().addHeader("Deprecation", "@1688169599").body("ok").build());
        runner.withPropertyValues("omen.strict.enabled=true").run(context -> {
            RestClient client = context.getBean(RestClient.Builder.class).baseUrl(url()).build();
            assertThat(catchThrowable(() -> client.get().uri("/v1/users").retrieve().body(String.class)))
                    .isInstanceOf(OmenStrictModeException.class);
        });
    }

    @Test
    void responseBodyAndStatusKept() {
        Throwable[] failures = new Throwable[2];
        server.enqueue(notFound());
        runner.run(context -> failures[0] = notFoundCall(context.getBean(RestClient.Builder.class)));
        server.enqueue(notFound());
        clients.run(context -> failures[1] = notFoundCall(context.getBean(RestClient.Builder.class)));

        assertThat(failures[0]).isInstanceOf(HttpClientErrorException.NotFound.class)
                .hasSameClassAs(failures[1]);
        assertThat(((HttpClientErrorException) failures[0]).getResponseBodyAsString())
                .isEqualTo(((HttpClientErrorException) failures[1]).getResponseBodyAsString())
                .isEqualTo("missing");
        assertThat(notices).singleElement().satisfies(n -> assertThat(n.status()).isEqualTo(404));
    }

    private static MockResponse notFound() {
        return new MockResponse.Builder().code(404).addHeader("X-Api-Warn", "retiring").body("missing").build();
    }

    private Throwable notFoundCall(RestClient.Builder builder) {
        return catchThrowable(() -> builder.baseUrl(url()).build().get().uri("/v1/users").retrieve()
                .body(String.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class UserOmen {
        final List<Notice> received = new CopyOnWriteArrayList<>();

        @Bean
        Omen userOmen() {
            return Omen.builder().logging(false)
                    .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).always())
                    .listener(received::add)
                    .build();
        }
    }
}
