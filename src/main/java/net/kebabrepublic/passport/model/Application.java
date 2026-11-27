package net.kebabrepublic.passport.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A pending passport application. At most one per player. */
public record Application(
        UUID owner,
        String ownerName,
        LocalDate birthDate,
        String gender,
        String city,
        Instant createdAt,
        Instant updatedAt) {
}
