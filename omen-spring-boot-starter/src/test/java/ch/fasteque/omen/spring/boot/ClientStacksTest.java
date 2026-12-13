package ch.fasteque.omen.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.Notice;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Omen;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/** spring-boot-starter spec: client stacks are optional. */
@SuppressWarnings("removal") // RestTemplateAutoConfiguration is deprecated for removal, still supported
class ClientStacksTest {

    private static final String REST_CLIENT_CUSTOMIZER = "omenRestClientCustomizer";
    private static final String REST_TEMPLATE_CUSTOMIZER = "omenRestTemplateCustomizer";
    private static final String WEB_CLIENT_CUSTOMIZER = "omenWebClientCustomizer";

    private final MockWebServer server = new MockWebServer();
    private final List<Notice> notices = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server.start();
        server.enqueue(new MockResponse.Builder().addHeader("Deprecation", "@1688169599").body("ok").build());
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private ApplicationContextRunner runner(FilteredClassLoader classLoader, Class<?>... clientAutoConfigurations) {
        return new ApplicationContextRunner()
                .withClassLoader(classLoader)
                .withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class))
                .withConfiguration(AutoConfigurations.of(clientAutoConfigurations))
                .withBean(NoticeListener.class, () -> notices::add);
    }

    @Test
    void blockingClientsOnly() {
        runner(new FilteredClassLoader("org.springframework.web.reactive", "reactor.",
                "org.springframework.boot.webclient"),
                RestClientAutoConfiguration.class, RestTemplateAutoConfiguration.class).run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasBean(REST_CLIENT_CUSTOMIZER).hasBean(REST_TEMPLATE_CUSTOMIZER)
                            .doesNotHaveBean(WEB_CLIENT_CUSTOMIZER);
                    context.getBean(RestClient.Builder.class).baseUrl(server.url("/").toString()).build()
                            .get().uri("/v1/users").retrieve().toBodilessEntity();
                });
        assertThat(notices).hasSize(1);
    }

    @Test
    void reactiveClientOnly() {
        runner(new FilteredClassLoader("org.springframework.boot.restclient"), WebClientAutoConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasBean(WEB_CLIENT_CUSTOMIZER)
                            .doesNotHaveBean(REST_CLIENT_CUSTOMIZER).doesNotHaveBean(REST_TEMPLATE_CUSTOMIZER);
                    context.getBean(WebClient.Builder.class).clientConnector(new JdkClientHttpConnector())
                            .baseUrl(server.url("/").toString()).build()
                            .get().uri("/v1/users").retrieve().toBodilessEntity().block();
                });
        assertThat(notices).hasSize(1);
    }

    @Test
    void noClientStack() {
        runner(new FilteredClassLoader("org.springframework.boot.restclient", "org.springframework.boot.webclient",
                "org.springframework.web.reactive", "reactor.")).run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(Omen.class)
                        .doesNotHaveBean(REST_CLIENT_CUSTOMIZER).doesNotHaveBean(REST_TEMPLATE_CUSTOMIZER)
                        .doesNotHaveBean(WEB_CLIENT_CUSTOMIZER));
    }
}
