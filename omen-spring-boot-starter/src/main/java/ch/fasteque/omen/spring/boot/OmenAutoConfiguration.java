package ch.fasteque.omen.spring.boot;

import ch.fasteque.omen.MatchListener;
import ch.fasteque.omen.NoticeListener;
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.spring.OmenClientHttpRequestInterceptor;
import ch.fasteque.omen.spring.OmenExchangeFilterFunction;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.webclient.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Auto-configuration for Omen: an {@link Omen} bean built from {@link OmenProperties}, unless the application defines
 * its own, registered on every client built from Spring Boot's {@code RestClient.Builder}, {@code RestTemplateBuilder}
 * and {@code WebClient.Builder}.
 *
 * <p>Every {@link NoticeListener} and {@link MatchListener} bean is added to the auto-configured instance, in bean
 * order. Setting
 * {@code omen.enabled=false} turns the whole auto-configuration off.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(name = "omen.enabled", matchIfMissing = true)
@EnableConfigurationProperties(OmenProperties.class)
public final class OmenAutoConfiguration {

    /** Creates the auto-configuration; Spring Boot instantiates it. */
    public OmenAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean
    Omen omen(OmenProperties properties, ObjectProvider<NoticeListener> listeners,
            ObjectProvider<MatchListener> matchListeners) {
        return OmenFactory.create(properties, listeners.orderedStream(), matchListeners.orderedStream());
    }

    // The customizers resolve Omen when a builder is customized, not through a bean condition: member classes are
    // processed before this class's @Bean methods, so a condition here would not see the Omen bean defined above.

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({RestClient.class, RestClientCustomizer.class})
    static class RestClientConfiguration {

        @Bean
        RestClientCustomizer omenRestClientCustomizer(ObjectProvider<Omen> omen) {
            return builder -> omen.ifUnique(o -> builder.requestInterceptor(new OmenClientHttpRequestInterceptor(o)));
        }
    }

    // RestTemplate (Spring Framework 7.1) and RestTemplateCustomizer (Spring Boot 4.2) are deprecated for removal but
    // still supported; class names keep the deprecated types out of the annotation.
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = {"org.springframework.web.client.RestTemplate",
            "org.springframework.boot.restclient.RestTemplateCustomizer"})
    @SuppressWarnings("removal")
    static class RestTemplateConfiguration {

        @Bean
        org.springframework.boot.restclient.RestTemplateCustomizer omenRestTemplateCustomizer(ObjectProvider<Omen> omen) {
            return restTemplate -> omen.ifUnique(
                    o -> restTemplate.getInterceptors().add(new OmenClientHttpRequestInterceptor(o)));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({WebClient.class, WebClientCustomizer.class})
    static class WebClientConfiguration {

        @Bean
        WebClientCustomizer omenWebClientCustomizer(ObjectProvider<Omen> omen) {
            return builder -> omen.ifUnique(o -> builder.filter(new OmenExchangeFilterFunction(o)));
        }
    }
}
