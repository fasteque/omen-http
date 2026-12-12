package ch.fasteque.omen.spring;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.fasteque.omen.Level;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Rule;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Runs one RestTemplate call through the blocking adapter and returns the number of notices. Loaded by
 * {@link StackIndependenceTest} in a class loader without spring-webflux and Reactor.
 */
@SuppressWarnings("removal")
public final class IsolatedRestTemplateCheck implements Callable<Integer> {

    @Override
    public Integer call() {
        AtomicInteger notices = new AtomicInteger();
        Omen omen = Omen.builder()
                .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN))
                .logging(false)
                .listener(notice -> notices.incrementAndGet())
                .build();
        RestTemplate template = new RestTemplate();
        template.getInterceptors().add(new OmenClientHttpRequestInterceptor(omen));
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo("https://api.example.com/v1/users"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN).header("X-Api-Warn", "retiring"));

        String body = template.getForObject("https://api.example.com/v1/users", String.class);
        server.verify();
        if (!"ok".equals(body)) {
            throw new IllegalStateException("unexpected body: " + body);
        }
        return notices.get();
    }
}
