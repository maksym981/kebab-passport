package net.kebabrepublic.passport.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A passport row. Immutable snapshot; changes produce a new instance from the database. */
public record Passport(
        long id,
        long number,
        UUID owner,
        String ownerName,
        LocalDate birthDate,
        String gender,
        LocalDate firstDay,
        String city,
        Instant issuedAt,
        UUID issuedBy,
        String issuedByName,
        Instant expiresAt,
        boolean revoked,
        Instant revokedAt,
        String revokedByName,
        String revokedReason,
        Instant updatedAt) {

    public PassportState state(Instant now) {
        if (revoked) {
            return PassportState.REVOKED;
        }
        return now.isBefore(expiresAt) ? PassportState.VALID : PassportState.EXPIRED;
    }

    public boolean isValid(Instant now) {
        return state(now) == PassportState.VALID;
    }
}
