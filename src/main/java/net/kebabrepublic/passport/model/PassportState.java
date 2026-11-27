package net.kebabrepublic.passport.model;

/** What a passport shows as its status. Expired is derived from the expiry date. */
public enum PassportState {
    VALID,
    EXPIRED,
    REVOKED
}
