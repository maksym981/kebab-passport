package net.kebabrepublic.passport.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Tamper-evident chaining: each entry's hash is SHA-256 over its own canonical content plus the
 * previous entry's hash. Changing, removing or reordering any entry breaks every later link.
 */
public final class HashChain {

    public static final String GENESIS = "0".repeat(64);

    private HashChain() {
    }

    /** Canonical, unambiguous encoding: every field is length-prefixed. */
    static String canonical(AuditEntry e) {
        StringBuilder sb = new StringBuilder(256);
        field(sb, Long.toString(e.id()));
        field(sb, Long.toString(e.time()));
        field(sb, e.actor());
        field(sb, e.actorName());
        field(sb, e.subject());
        field(sb, e.subjectName());
        field(sb, e.action());
        field(sb, e.before());
        field(sb, e.after());
        field(sb, e.details());
        return sb.toString();
    }

    private static void field(StringBuilder sb, String value) {
        String v = value == null ? "" : value;
        sb.append(v.length()).append(':').append(v).append(';');
    }

    public static String hash(AuditEntry entry, String prevHash) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(prevHash.getBytes(StandardCharsets.UTF_8));
            md.update((byte) '\n');
            md.update(canonical(entry).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Returns a copy of {@code entry} linked to {@code prevHash}. */
    public static AuditEntry link(AuditEntry entry, long id, String prevHash) {
        AuditEntry withId = entry.withChain(id, prevHash, "");
        return withId.withChain(id, prevHash, hash(withId, prevHash));
    }

    /** Result of walking the chain. {@code brokenId} is -1 when the chain is intact. */
    public record Verification(long checked, long brokenId, String reason) {
        public boolean ok() {
            return brokenId < 0;
        }
    }

    /** Incremental verifier so very long logs can be streamed from the database. */
    public static final class Verifier {
        private String expectedPrev = GENESIS;
        private long checked;
        private long brokenId = -1;
        private String reason = "";

        /** @return false once a broken entry has been found */
        public boolean accept(AuditEntry e) {
            if (brokenId >= 0) {
                return false;
            }
            if (!expectedPrev.equals(e.prevHash())) {
                brokenId = e.id();
                reason = "prev-hash";
                return false;
            }
            if (!hash(e, e.prevHash()).equals(e.hash())) {
                brokenId = e.id();
                reason = "content";
                return false;
            }
            expectedPrev = e.hash();
            checked++;
            return true;
        }

        public Verification result() {
            return new Verification(checked, brokenId, reason);
        }
    }

    public static Verification verify(Iterable<AuditEntry> entries) {
        Verifier v = new Verifier();
        for (AuditEntry e : entries) {
            if (!v.accept(e)) {
                break;
            }
        }
        return v.result();
    }
}
