package net.kebabrepublic.passport.util;

import java.time.Duration;
import java.time.Instant;

/** Passport validity rules. */
public final class Expiry {

    private Expiry() {
    }

    /** Expiry for a passport issued or renewed at {@code from}, valid for {@code months} calendar months. */
    public static Instant expiresAt(Instant from, int months) {
        return from.atZone(Dates.zone()).plusMonths(months).toInstant();
    }

    public static boolean isExpired(Instant expiresAt, Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** Whole days left until expiry, rounded up; 0 or less once expired. */
    public static long daysLeft(Instant expiresAt, Instant now) {
        Duration left = Duration.between(now, expiresAt);
        if (left.isNegative() || left.isZero()) {
            return 0;
        }
        long days = left.toDays();
        return left.minusDays(days).isZero() ? days : days + 1;
    }

    /** Whether the owner should get a reminder on join. */
    public static boolean shouldRemind(Instant expiresAt, Instant now, int remindDaysBefore) {
        if (isExpired(expiresAt, now)) {
            return true;
        }
        return daysLeft(expiresAt, now) <= remindDaysBefore;
    }
}
