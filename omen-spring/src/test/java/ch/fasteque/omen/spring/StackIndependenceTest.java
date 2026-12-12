package ch.fasteque.omen.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;

/** spring-adapter spec, "Client stacks are independent": RestTemplate works without spring-webflux and Reactor. */
class StackIndependenceTest {

    /** A class loader over the test runtime classpath minus spring-webflux and reactor-core, with no app parent. */
    private static URLClassLoader withoutWebFlux() throws MalformedURLException {
        List<URL> urls = new ArrayList<>();
        int removed = 0;
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            String name = new File(entry).getName();
            if (name.startsWith("spring-webflux-") || name.startsWith("reactor-core-")) {
                removed++;
                continue;
            }
            urls.add(new File(entry).toURI().toURL());
        }
        assertThat(removed).as("spring-webflux and reactor-core removed from the classpath").isEqualTo(2);
        return new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    }

    @Test
    void restTemplateWorksWithoutWebFlux() throws Exception {
        try (URLClassLoader loader = withoutWebFlux()) {
            assertThatThrownBy(() -> Class.forName("reactor.core.publisher.Mono", false, loader))
                    .isInstanceOf(ClassNotFoundException.class);

            Class<?> check = Class.forName(IsolatedRestTemplateCheck.class.getName(), true, loader);
            assertThat(check.getClassLoader()).isSameAs(loader);
            @SuppressWarnings("unchecked")
            Callable<Integer> callable = (Callable<Integer>) check.getConstructor().newInstance();

            assertThat(callable.call()).isEqualTo(1);
        }
    }

    @Test
    void reactiveAdapterNeedsWebFlux() throws Exception {
        // Sanity check that the isolation is real: the WebClient adapter cannot link without WebFlux.
        try (URLClassLoader loader = withoutWebFlux()) {
            assertThatThrownBy(() -> Class.forName(OmenExchangeFilterFunction.class.getName(), true, loader))
                    .isInstanceOf(NoClassDefFoundError.class);
        }
    }
}
