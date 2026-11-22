package ch.fasteque.omen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResponseInfoTest {

    private static final URI URI_ = URI.create("https://api.example.com/v1");

    @Test
    void headerLookupIsCaseInsensitive() {
        ResponseInfo r = new ResponseInfo("GET", URI_, 200, Map.of("x-api-warn", List.of("soon")));
        assertThat(r.header("X-Api-Warn")).containsExactly("soon");
        assertThat(r.header("X-API-WARN")).containsExactly("soon");
        assertThat(r.header("Missing")).isEmpty();
    }

    @Test
    void namesDifferingInCaseAreMerged() {
        Map<String, List<String>> headers = new java.util.LinkedHashMap<>();
        headers.put("Link", List.of("<a>; rel=x"));
        headers.put("link", List.of("<b>; rel=y"));
        ResponseInfo r = new ResponseInfo("GET", URI_, 200, headers);
        assertThat(r.header("LINK")).containsExactly("<a>; rel=x", "<b>; rel=y");
    }

    @Test
    void callerMapIsCopiedAndNeverChanged() {
        List<String> values = new ArrayList<>(List.of("a"));
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("X-Flag", values);
        Map<String, List<String>> before = Map.of("X-Flag", List.of("a"));
        ResponseInfo r = new ResponseInfo("GET", URI_, 200, headers);

        values.add("b");
        headers.put("Other", List.of("c"));

        assertThat(r.header("X-Flag")).containsExactly("a");
        assertThat(r.headers()).containsOnlyKeys("X-Flag");
        assertThatThrownBy(() -> r.headers().put("Y", List.of())).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> r.header("X-Flag").add("z")).isInstanceOf(UnsupportedOperationException.class);
        headers.remove("Other");
        values.remove("b");
        assertThat(headers).isEqualTo(before);
    }

    @Test
    void rejectsNulls() {
        assertThatThrownBy(() -> new ResponseInfo(null, URI_, 200, Map.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ResponseInfo("GET", null, 200, Map.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ResponseInfo("GET", URI_, 200, null)).isInstanceOf(NullPointerException.class);
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> new ResponseInfo("GET", URI_, 200, Map.of("X", withNull)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void noticeCopiesItsCollections() {
        List<String> values = new ArrayList<>(List.of("v"));
        Map<String, String> attributes = new HashMap<>(Map.of("k", "v"));
        Notice n = new Notice("r", Level.WARN, "X", values, "GET", URI_, 200, "GET api.example.com/v1",
                Instant.EPOCH, "m", attributes);
        values.add("w");
        attributes.put("k2", "v2");
        assertThat(n.values()).containsExactly("v");
        assertThat(n.attributes()).containsOnlyKeys("k");
        assertThatThrownBy(() -> n.attributes().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }
}
