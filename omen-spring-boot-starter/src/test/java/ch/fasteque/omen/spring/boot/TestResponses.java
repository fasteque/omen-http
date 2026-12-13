package ch.fasteque.omen.spring.boot;

import ch.fasteque.omen.Omen;
import ch.fasteque.omen.Notice;
import ch.fasteque.omen.ResponseInfo;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

/** Shared helpers: a runner with the starter only, and responses evaluated directly against the Omen bean. */
final class TestResponses {

    static final URI USERS = URI.create("https://api.example.com/v1/users");

    private TestResponses() {
    }

    static ApplicationContextRunner starterOnly() {
        return new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(OmenAutoConfiguration.class));
    }

    /** A 200 GET response to {@link #USERS} with the given header pairs (name, value, name, value, ...). */
    static ResponseInfo response(String... headerPairs) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (int i = 0; i < headerPairs.length; i += 2) {
            headers.computeIfAbsent(headerPairs[i], k -> new java.util.ArrayList<>()).add(headerPairs[i + 1]);
        }
        return new ResponseInfo("GET", USERS, 200, headers);
    }

    static List<Notice> evaluate(ApplicationContext context, String... headerPairs) {
        return context.getBean(Omen.class).evaluate(response(headerPairs));
    }
}
