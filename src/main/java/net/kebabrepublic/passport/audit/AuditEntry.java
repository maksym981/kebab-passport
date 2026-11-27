package net.kebabrepublic.passport.audit;

/**
 * One immutable audit log record. {@code actor} and {@code subject} are UUID strings or
 * symbolic values such as {@code CONSOLE} / {@code SYSTEM}; they may be empty.
 */
public record AuditEntry(
        long id,
        long time,
        String actor,
        String actorName,
        String subject,
        String subjectName,
        String action,
        String before,
        String after,
        String details,
        String prevHash,
        String hash) {

    /** Same entry content with the computed chain fields filled in. */
    public AuditEntry withChain(long newId, String newPrevHash, String newHash) {
        return new AuditEntry(newId, time, actor, actorName, subject, subjectName, action,
                before, after, details, newPrevHash, newHash);
    }
}
