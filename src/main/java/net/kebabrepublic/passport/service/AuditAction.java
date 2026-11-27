package net.kebabrepublic.passport.service;

/** Action names stored in the audit log. Never rename existing values. */
public enum AuditAction {
    APPLICATION_SUBMIT,
    APPLICATION_UPDATE,
    APPLICATION_CANCEL,
    APPLICATION_REJECT,
    PASSPORT_ISSUE,
    PASSPORT_EDIT,
    PASSPORT_RENEW,
    PASSPORT_REVOKE,
    PASSPORT_REISSUE,
    RESIDENCE_CHANGE,
    MARK_ADD,
    MARK_REMOVE,
    MARK_EXPIRE,
    INSPECT,
    BORDER_VIOLATION,
    BAN_VIOLATION,
    LOG_EXPORT
}
