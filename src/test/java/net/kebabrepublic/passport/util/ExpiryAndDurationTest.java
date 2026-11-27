package net.kebabrepublic.passport.util;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpiryAndDurationTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final Instant NOW = ZonedDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZONE).toInstant();

    @BeforeAll
    static void zone() {
        Dates.setZone(ZONE);
    }

    @Test
    void threeMonthsUsesCalendarMonths() {
        Instant exp = Expiry.expiresAt(NOW, 3);
        assertEquals(ZonedDateTime.of(2027, 2, 28, 12, 0, 0, 0, ZONE).toInstant(), exp); // Feb has no 30th
    }

    @Test
    void expiredExactlyAtExpiry() {
        Instant exp = Expiry.expiresAt(NOW, 3);
        assertFalse(Expiry.isExpired(exp, exp.minusSeconds(1)));
        assertTrue(Expiry.isExpired(exp, exp));
    }

    @Test
    void daysLeftRoundsUp() {
        Instant exp = NOW.plusSeconds(86_400L * 14 + 60);
        assertEquals(15, Expiry.daysLeft(exp, NOW));
        assertEquals(14, Expiry.daysLeft(NOW.plusSeconds(86_400L * 14), NOW));
        assertEquals(0, Expiry.daysLeft(NOW.minusSeconds(1), NOW));
    }

    @Test
    void remindsFourteenDaysBeforeAndAfterExpiry() {
        assertFalse(Expiry.shouldRemind(NOW.plusSeconds(86_400L * 15), NOW, 14));
        assertTrue(Expiry.shouldRemind(NOW.plusSeconds(86_400L * 14), NOW, 14));
        assertTrue(Expiry.shouldRemind(NOW.minusSeconds(86_400L * 100), NOW, 14));
    }

    @Test
    void parsesSimpleDurations() {
        assertEquals(NOW.plusSeconds(86_400L * 30), Durations.resolveExpiry("30d", NOW).orElseThrow());
        assertEquals(NOW.plusSeconds(3_600L * 12), Durations.resolveExpiry("12h", NOW).orElseThrow());
        assertEquals(NOW.plusSeconds(86_400L * 17), Durations.resolveExpiry("2w3d", NOW).orElseThrow());
        assertEquals(ZonedDateTime.of(2027, 1, 30, 12, 0, 0, 0, ZONE).toInstant(),
                Durations.resolveExpiry("2mo", NOW).orElseThrow());
        assertEquals(ZonedDateTime.of(2027, 11, 30, 12, 0, 0, 0, ZONE).toInstant(),
                Durations.resolveExpiry("1Y", NOW).orElseThrow());
    }

    @Test
    void endDateIsValidThroughThatDay() {
        Instant end = Durations.resolveExpiry("31.12.2026", NOW).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 31), end.atZone(ZONE).toLocalDate());
        assertEquals(LocalDate.of(2027, 1, 1), end.plusMillis(1).atZone(ZONE).toLocalDate());
    }

    @Test
    void rejectsInvalidDurations() {
        assertTrue(Durations.resolveExpiry("abc", NOW).isEmpty());
        assertTrue(Durations.resolveExpiry("0d", NOW).isEmpty());
        assertTrue(Durations.resolveExpiry("10x", NOW).isEmpty());
        assertTrue(Durations.resolveExpiry("01.01.2020", NOW).isEmpty()); // in the past
        assertTrue(Durations.resolveExpiry("", NOW).isEmpty());
        assertFalse(Durations.looksLikeExpiry("строитель"));
        assertTrue(Durations.looksLikeExpiry("7d"));
        assertTrue(Durations.looksLikeExpiry("01.02.2027"));
    }

    @Test
    void birthDateValidation() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertEquals(LocalDate.of(2005, 3, 15), Dates.parseBirthDate("15.03.2005", today).orElseThrow());
        assertTrue(Dates.parseBirthDate("31.02.2005", today).isEmpty());
        assertTrue(Dates.parseBirthDate("1.3.2005", today).isEmpty());
        assertTrue(Dates.parseBirthDate("01.12.2026", today).isEmpty());
        assertTrue(Dates.parseBirthDate("01.01.1899", today).isEmpty());
        assertTrue(Dates.parseBirthDate("29.02.2004", today).isPresent());
        assertTrue(Dates.parseBirthDate("29.02.2005", today).isEmpty());
    }

    @Test
    void remainingFormatting() {
        assertEquals("3 д. 4 ч.", Durations.formatRemaining(java.time.Duration.ofHours(76)));
        assertEquals("45 мин.", Durations.formatRemaining(java.time.Duration.ofMinutes(45)));
    }
}
