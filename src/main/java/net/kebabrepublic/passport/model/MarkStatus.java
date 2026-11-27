package net.kebabrepublic.passport.model;

/** Stored status of a mark. Expiry is derived from the expiry date, not stored. */
public enum MarkStatus {
    ACTIVE,
    /** Removed by staff, a mayor or the court. */
    REMOVED,
    /** Superseded, e.g. an old residence after a move. */
    REPLACED
}
