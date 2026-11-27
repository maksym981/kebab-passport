package net.kebabrepublic.passport.model;

import java.time.Instant;
import java.util.UUID;

/** A mark in a passport. Marks are never deleted; inactive ones stay as history. */
public record Mark(
        long id,
        long passportId,
        MarkType type,
        String target,
        String text,
        UUID issuer,
        String issuerName,
        Instant issuedAt,
        Instant expiresAt,
        MarkStatus status,
        Instant removedAt,
        String removedByName,
        String removedReason) {

    public boolean isExpired(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    public boolean isActive(Instant now) {
        return status == MarkStatus.ACTIVE && !isExpired(now);
    }

    public Mark withPassportId(long newPassportId) {
        return new Mark(id, newPassportId, type, target, text, issuer, issuerName, issuedAt, expiresAt,
                status, removedAt, removedByName, removedReason);
    }
}
