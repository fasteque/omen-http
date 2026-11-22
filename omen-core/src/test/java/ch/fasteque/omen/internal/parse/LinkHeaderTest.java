package ch.fasteque.omen.internal.parse;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.internal.parse.LinkHeader.Link;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class LinkHeaderTest {

    private static final URI BASE = URI.create("https://api.example.com/v1/users");

    @Test
    void parsesRfc9745Example() {
        List<Link> links = LinkHeader.parse(
                List.of("<https://developer.example.com/deprecation>; rel=\"deprecation\"; type=\"text/html\""), BASE);
        assertThat(links).containsExactly(
                new Link(URI.create("https://developer.example.com/deprecation"), java.util.Set.of("deprecation")));
    }

    @Test
    void parsesRfc8288ExamplesAndResolvesRelativeTargets() {
        List<Link> links = LinkHeader.parse(List.of(
                "<http://example.com/TheBook/chapter2>; rel=\"previous\"; title=\"previous chapter\"",
                "</>; rel=\"http://example.net/foo\"",
                "</terms>; rel=\"copyright\"; anchor=\"#foo\""), BASE);
        assertThat(links).extracting(Link::target).containsExactly(
                URI.create("http://example.com/TheBook/chapter2"),
                URI.create("https://api.example.com/"),
                URI.create("https://api.example.com/terms"));
        assertThat(links.get(1).rels()).containsExactly("http://example.net/foo");
    }

    @Test
    void multipleLinksInOneLineAndCommaInsideQuotes() {
        List<Link> links = LinkHeader.parse(List.of(
                "<https://developer.example.com/deprecation>; rel=\"deprecation\"; title=\"a, b\", "
                        + "</v2/users>; rel=\"successor-version\""), BASE);
        assertThat(LinkHeader.firstTarget(links, "deprecation"))
                .isEqualTo(URI.create("https://developer.example.com/deprecation"));
        assertThat(LinkHeader.firstTarget(links, "successor-version"))
                .isEqualTo(URI.create("https://api.example.com/v2/users"));
    }

    @Test
    void relationListsAndCaseInsensitivity() {
        List<Link> links = LinkHeader.parse(
                List.of("<https://example.com/s>; REL=\"Sunset  Deprecation\"", "<https://example.com/t>; rel=Sunset"),
                BASE);
        assertThat(links.get(0).rels()).containsExactly("sunset", "deprecation");
        assertThat(links.get(1).rels()).containsExactly("sunset");
        assertThat(LinkHeader.firstTarget(links, "SUNSET")).isEqualTo(URI.create("https://example.com/s"));
    }

    @Test
    void onlyFirstRelParameterCounts() {
        List<Link> links = LinkHeader.parse(List.of("<https://e.com/>; rel=a; rel=b"), BASE);
        assertThat(links.get(0).rels()).containsExactly("a");
    }

    @Test
    void unterminatedTargetKeepsEarlierLinksAndNeverThrows() {
        List<Link> links = LinkHeader.parse(
                List.of("<https://e.com/a>; rel=deprecation, <https://e.com/b; rel=sunset"), BASE);
        assertThat(links).extracting(Link::target).containsExactly(URI.create("https://e.com/a"));
    }

    @Test
    void malformedInputsNeverThrow() {
        assertThat(LinkHeader.parse(null, BASE)).isEmpty();
        assertThat(LinkHeader.parse(Arrays.asList((String) null), BASE)).isEmpty();
        assertThat(LinkHeader.parse(List.of("", "   ", "garbage", "<", "<a b c>; rel=x",
                "<https://e.com/>; rel=\"unterminated", "<https://e.com/> junk", "<https://e.com/>;;=;"), BASE))
                .isEmpty();
        assertThat(LinkHeader.parse(List.of("</x>; rel=a"), null)).extracting(Link::target)
                .containsExactly(URI.create("/x"));
    }
}
