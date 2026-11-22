package ch.fasteque.omen;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EndpointKeyFunctionTest {

    private static String key(String method, String uri) {
        return EndpointKeyFunction.defaultFunction().key(method, URI.create(uri));
    }

    @Test
    void numericAndUuidSegmentsCollapse() {
        String expected = "GET api.example.com/v1/users/{id}/keys/{id}";
        assertThat(key("GET", "https://API.example.com/v1/users/42/keys/3f2b8c9e-1d4a-4e5f-9a7b-0c1d2e3f4a5b?x=1"))
                .isEqualTo(expected);
        assertThat(key("get", "https://api.example.com/v1/users/7/keys/00000000-0000-0000-0000-000000000000/"))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "GET, http://localhost:8080/health,             GET localhost:8080/health",
        "GET, http://localhost:80/health,               GET localhost/health",
        "GET, https://api.example.com:443/a,            GET api.example.com/a",
        "GET, https://api.example.com:8443/a,           GET api.example.com:8443/a",
        "GET, https://api.example.com/v2/items/abc123,  GET api.example.com/v2/items/abc123",
        "GET, https://api.example.com,                  GET api.example.com/",
        "GET, https://api.example.com/,                 GET api.example.com/",
        "GET, https://api.example.com/a#frag,           GET api.example.com/a",
        "POST, https://api.example.com/v1/users,        POST api.example.com/v1/users",
        "GET, https://api.example.com/v1/2024/report,   GET api.example.com/v1/{id}/report",
        "GET, https://api.example.com/v1/3F2B8C9E-1D4A-4E5F-9A7B-0C1D2E3F4A5B, GET api.example.com/v1/{id}",
        "GET, /relative/7,                              GET /relative/{id}"
    })
    void defaultKeyNormalization(String method, String uri, String expected) {
        assertThat(key(method, uri)).isEqualTo(expected);
    }
}
