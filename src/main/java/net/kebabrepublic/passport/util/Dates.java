package net.kebabrepublic.passport.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Optional;

/** Date helpers. All dates shown to players use DD.MM.YYYY in the configured zone. */
public final class Dates {

    public static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd.MM.uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    public static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    private static volatile ZoneId zone = ZoneId.of("Europe/Moscow");

    private Dates() {
    }

    public static ZoneId zone() {
        return zone;
    }

    public static void setZone(ZoneId newZone) {
        zone = newZone;
    }

    /** Parses a strict DD.MM.YYYY date. Returns empty for anything malformed, e.g. 31.02.2000. */
    public static Optional<LocalDate> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String trimmed = text.trim();
        if (!trimmed.matches("\\d{2}\\.\\d{2}\\.\\d{4}")) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(trimmed, DISPLAY));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** Birth dates must be real dates, not in the future, and not absurdly old. */
    public static Optional<LocalDate> parseBirthDate(String text, LocalDate today) {
        return parse(text).filter(d -> !d.isAfter(today) && d.getYear() >= 1900);
    }

    public static String format(LocalDate date) {
        return date == null ? "—" : DISPLAY.format(date);
    }

    public static String format(Instant instant) {
        return instant == null ? "—" : DISPLAY.format(instant.atZone(zone));
    }

    public static String formatTime(Instant instant) {
        return instant == null ? "—" : DISPLAY_TIME.format(instant.atZone(zone));
    }

    public static LocalDate toLocalDate(Instant instant) {
        return instant.atZone(zone).toLocalDate();
    }

    public static Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(zone).toInstant();
    }

    public static Instant endOfDay(LocalDate date) {
        return date.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1);
    }
}
