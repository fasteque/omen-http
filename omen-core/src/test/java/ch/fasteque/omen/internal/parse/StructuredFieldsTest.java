package ch.fasteque.omen.internal.parse;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.internal.parse.StructuredFields.Item;
import ch.fasteque.omen.internal.parse.StructuredFields.Token;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class StructuredFieldsTest {

    @Test
    void parsesRfc9745DateItem() {
        Item item = StructuredFields.parseItem("@1688169599").orElseThrow();
        assertThat(item.value()).isEqualTo(Instant.parse("2023-06-30T23:59:59Z"));
        assertThat(item.parameters()).isEmpty();
    }

    @Test
    void parsesRateLimitListWithParameters() {
        List<Item> items = StructuredFields.parseList("\"burst\";r=40;t=1, \"daily\";r=5;t=3600").orElseThrow();
        assertThat(items).hasSize(2);
        assertThat(items.get(0).textValue()).contains("burst");
        assertThat(items.get(0).integerParameter("r")).contains(40L);
        assertThat(items.get(0).integerParameter("t")).contains(1L);
        assertThat(items.get(1).textValue()).contains("daily");
        assertThat(items.get(1).integerParameter("r")).contains(5L);
        assertThat(items.get(1).integerParameter("t")).contains(3600L);
    }

    @Test
    void parsesOtherBareItemTypes() {
        List<Item> items = StructuredFields.parseList("token-1, \"a \\\"q\\\" \\\\\", -42, 4.5, ?1, ?0, :AQID:")
                .orElseThrow();
        assertThat(items).extracting(Item::value).containsExactly(
                new Token("token-1"), "a \"q\" \\", -42L, 4.5, true, false,
                new StructuredFields.ByteSequence("AQID"));
    }

    @Test
    void bareParameterIsTrue() {
        Item item = StructuredFields.parseItem("abc;flag;n=1").orElseThrow();
        assertThat(item.parameters()).containsEntry("flag", true).containsEntry("n", 1L);
    }

    @Test
    void emptyListIsValid() {
        assertThat(StructuredFields.parseList("")).hasValueSatisfying(l -> assertThat(l).isEmpty());
    }

    @Test
    void largestIntegerIsAccepted() {
        assertThat(StructuredFields.parseItem("999999999999999").orElseThrow().value())
                .isEqualTo(999_999_999_999_999L);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "\"unterminated",
        "@",
        "@abc",
        "@1.5",
        "1000000000000000",       // 16 digits: integer overflow
        "99999999999999999999",
        "\"burst\";r=40 garbage", // trailing garbage
        "a, ",                    // trailing comma
        ",a",
        "a;R=1",                  // keys are lower-case
        "(a b)",                  // inner lists not supported
        "\"bad \\x escape\"",
        ":not base64!:",
        "?2",
        "1.2345"
    })
    void malformedValuesAreEmptyAndNeverThrow(String value) {
        assertThat(StructuredFields.parseList(value)).isEmpty();
        assertThat(StructuredFields.parseItem(value)).isEmpty();
    }

    @Test
    void itemRejectsLists() {
        assertThat(StructuredFields.parseItem("a, b")).isEmpty();
    }
}
