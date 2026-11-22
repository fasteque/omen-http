package ch.fasteque.omen;

import static ch.fasteque.omen.TestSupport.get;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fasteque.omen.TestSupport.RecordingSink;
import org.junit.jupiter.api.Test;

class MalformedValuesTest {

    private static final String URI = "https://api.example.com/v1/users/42";

    @Test
    void garbageDateDoesNotHoldDoesNotThrowAndLogsOneDebugRecord() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink).strict(Level.DEBUG)
                .rule(Rule.header("Sunset").whenDateInPast().log(Level.ERROR))
                .build();

        assertThat(omen.evaluate(get(URI, "Sunset", "next tuesday"))).isEmpty();

        assertThat(sink.records()).hasSize(1);
        assertThat(sink.records().get(0).level()).isEqualTo(System.Logger.Level.DEBUG);
        assertThat(sink.records().get(0).message())
                .contains("sunset", "Sunset", "next tuesday", "GET api.example.com/v1/users/{id}");
    }

    @Test
    void repeatedGarbageIsLoggedOncePerRuleHeaderAndEndpoint() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink)
                .rule(Rule.header("Sunset").whenDateInPast().log(Level.ERROR))
                .build();

        for (int i = 0; i < 100; i++) {
            omen.evaluate(get(URI, "Sunset", "next tuesday"));
        }
        assertThat(sink.at(System.Logger.Level.DEBUG)).hasSize(1);

        omen.evaluate(get("https://api.example.com/v1/orders", "Sunset", "next tuesday"));
        assertThat(sink.at(System.Logger.Level.DEBUG)).hasSize(2);
    }

    @Test
    void malformedOccurrenceDoesNotHideAValidOne() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink)
                .rule(Rule.header("X-Remaining").whenBelow(10).log(Level.WARN))
                .build();
        assertThat(omen.evaluate(get(URI, "X-Remaining", "lots", "X-Remaining", "3"))).hasSize(1);
        assertThat(sink.at(System.Logger.Level.DEBUG)).hasSize(1);
    }

    @Test
    void longMalformedValuesAreTruncatedInTheLog() {
        RecordingSink sink = new RecordingSink();
        Omen omen = TestSupport.builder(sink)
                .rule(Rule.header("X-Remaining").whenBelow(10).log(Level.WARN))
                .build();
        omen.evaluate(get(URI, "X-Remaining", "x".repeat(10_000)));
        assertThat(sink.records().get(0).message()).hasSizeLessThan(400);
    }
}
