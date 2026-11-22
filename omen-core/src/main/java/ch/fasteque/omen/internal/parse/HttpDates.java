package ch.fasteque.omen.internal.parse;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses HTTP-date values (RFC 9110 section 5.6.7): IMF-fixdate, plus the obsolete RFC 850 and asctime forms that
 * recipients are required to accept. Never throws on bad input.
 */
public final class HttpDates {

    private static final List<String> SHORT_DAYS = List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
    private static final List<String> LONG_DAYS =
            List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday");
    private static final List<String> MONTHS =
            List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec");

    private static final String TIME = "(\\d{2}):(\\d{2}):(\\d{2})";
    /** {@code Sun, 06 Nov 1994 08:49:37 GMT} */
    private static final Pattern IMF_FIXDATE =
            Pattern.compile("([A-Za-z]{3}), (\\d{2}) ([A-Za-z]{3}) (\\d{4}) " + TIME + " GMT");
    /** {@code Sunday, 06-Nov-94 08:49:37 GMT} */
    private static final Pattern RFC_850 =
            Pattern.compile("([A-Za-z]{6,9}), (\\d{2})-([A-Za-z]{3})-(\\d{2}) " + TIME + " GMT");
    /** {@code Sun Nov  6 08:49:37 1994} */
    private static final Pattern ASCTIME =
            Pattern.compile("([A-Za-z]{3}) ([A-Za-z]{3}) ([ \\d]\\d) " + TIME + " (\\d{4})");

    private HttpDates() {
    }

    /**
     * Parses an HTTP-date.
     *
     * @param value the header value, may be {@code null}
     * @param now   the current instant, used to resolve two-digit years of the RFC 850 form
     * @return the instant, or empty if {@code value} is not a valid HTTP-date
     */
    public static Optional<Instant> parse(String value, Instant now) {
        if (value == null) {
            return Optional.empty();
        }
        String v = value.strip();
        Matcher m = IMF_FIXDATE.matcher(v);
        if (m.matches()) {
            return build(SHORT_DAYS.indexOf(m.group(1)), Integer.parseInt(m.group(4)), m.group(3), m.group(2),
                    m.group(5), m.group(6), m.group(7));
        }
        m = RFC_850.matcher(v);
        if (m.matches()) {
            int year = resolveTwoDigitYear(Integer.parseInt(m.group(4)), now);
            return build(LONG_DAYS.indexOf(m.group(1)), year, m.group(3), m.group(2), m.group(5), m.group(6),
                    m.group(7));
        }
        m = ASCTIME.matcher(v);
        if (m.matches()) {
            return build(SHORT_DAYS.indexOf(m.group(1)), Integer.parseInt(m.group(7)), m.group(2),
                    m.group(3).strip(), m.group(4), m.group(5), m.group(6));
        }
        return Optional.empty();
    }

    /** RFC 9110: a two-digit year more than 50 years in the future is the most recent past year with those digits. */
    private static int resolveTwoDigitYear(int twoDigits, Instant now) {
        int currentYear = LocalDateTime.ofInstant(now, ZoneOffset.UTC).getYear();
        int year = (currentYear / 100) * 100 + twoDigits;
        if (year > currentYear + 50) {
            year -= 100;
        } else if (year < currentYear - 49) {
            year += 100;
        }
        return year;
    }

    private static Optional<Instant> build(int dayIndex, int year, String month, String day, String hour,
                                           String minute, String second) {
        int monthIndex = MONTHS.indexOf(month);
        if (dayIndex < 0 || monthIndex < 0) {
            return Optional.empty();
        }
        try {
            LocalDateTime dateTime = LocalDateTime.of(year, monthIndex + 1, Integer.parseInt(day),
                    Integer.parseInt(hour), Integer.parseInt(minute), Integer.parseInt(second));
            if (dateTime.getDayOfWeek() != DayOfWeek.of(dayIndex + 1)) {
                return Optional.empty();
            }
            return Optional.of(dateTime.toInstant(ZoneOffset.UTC));
        } catch (DateTimeException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}
