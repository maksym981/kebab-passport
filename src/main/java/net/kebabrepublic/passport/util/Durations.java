package net.kebabrepublic.passport.util;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses durations such as {@code 30d}, {@code 2w}, {@code 12h}, {@code 3mo}, {@code 1y},
 * combinations like {@code 1w3d}, or an end date {@code DD.MM.YYYY} (valid through that day).
 */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d{1,5})(mo|y|w|d|h|m)");
    private static final Pattern WHOLE = Pattern.compile("(?:\\d{1,5}(?:mo|y|w|d|h|m))+");

    private Durations() {
    }

    /** True if the token looks like a duration or a date, without resolving it. */
    public static boolean looksLikeExpiry(String token) {
        if (token == null) {
            return false;
        }
        String t = token.trim().toLowerCase();
        return WHOLE.matcher(t).matches() || Dates.parse(t).isPresent();
    }

    /**
     * Resolves a duration or end date to an absolute expiry instant.
     *
     * @return empty if the token is invalid or resolves to a moment not after {@code now}
     */
    public static Optional<Instant> resolveExpiry(String token, Instant now) {
        if (token == null) {
            return Optional.empty();
        }
        String t = token.trim().toLowerCase();
        Optional<LocalDate> date = Dates.parse(t);
        if (date.isPresent()) {
            Instant end = Dates.endOfDay(date.get());
            return end.isAfter(now) ? Optional.of(end) : Optional.empty();
        }
        if (!WHOLE.matcher(t).matches()) {
            return Optional.empty();
        }
        ZonedDateTime at = now.atZone(Dates.zone());
        Matcher m = PART.matcher(t);
        boolean any = false;
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            if (n == 0) {
                continue;
            }
            any = true;
            at = switch (m.group(2)) {
                case "y" -> at.plusYears(n);
                case "mo" -> at.plusMonths(n);
                case "w" -> at.plusWeeks(n);
                case "d" -> at.plusDays(n);
                case "h" -> at.plusHours(n);
                case "m" -> at.plusMinutes(n);
                default -> at;
            };
        }
        if (!any) {
            return Optional.empty();
        }
        return Optional.of(at.toInstant());
    }

    /** Short Russian rendering of a remaining duration, e.g. "3 д. 4 ч.". */
    public static String formatRemaining(Duration d) {
        if (d.isNegative() || d.isZero()) {
            return "0 мин.";
        }
        long days = d.toDays();
        long hours = d.toHoursPart();
        long minutes = d.toMinutesPart();
        StringBuilder sb = new StringBuilder();
        if (days > 0) {
            sb.append(days).append(" д. ");
        }
        if (hours > 0) {
            sb.append(hours).append(" ч. ");
        }
        if (days == 0 && (minutes > 0 || sb.isEmpty())) {
            sb.append(minutes).append(" мин. ");
        }
        return sb.toString().trim();
    }
}
