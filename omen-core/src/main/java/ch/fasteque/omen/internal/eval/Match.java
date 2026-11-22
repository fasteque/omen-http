package ch.fasteque.omen.internal.eval;

import ch.fasteque.omen.Level;
import java.util.List;
import java.util.Map;

/**
 * The branch of a rule that matched a response, before Omen turns it into a notice.
 *
 * @param level      the branch level
 * @param once       whether the branch fires once per endpoint
 * @param header     the header the notice is about
 * @param values     that header's values in the response
 * @param message    human-readable description
 * @param attributes rule-specific details
 */
public record Match(Level level, boolean once, String header, List<String> values, String message,
                    Map<String, String> attributes) {
}
