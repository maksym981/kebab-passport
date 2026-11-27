package net.kebabrepublic.passport.audit;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HashChainTest {

    private static AuditEntry draft(String action, String after) {
        return new AuditEntry(0, 1_700_000_000_000L, "actor-uuid", "Clerk", "subject-uuid", "Citizen",
                action, "", after, "", "", "");
    }

    private static List<AuditEntry> chain(int n) {
        List<AuditEntry> out = new ArrayList<>();
        String prev = HashChain.GENESIS;
        for (int i = 1; i <= n; i++) {
            AuditEntry e = HashChain.link(draft("ACTION_" + i, "value " + i), i, prev);
            out.add(e);
            prev = e.hash();
        }
        return out;
    }

    @Test
    void intactChainVerifies() {
        HashChain.Verification v = HashChain.verify(chain(50));
        assertTrue(v.ok());
        assertEquals(50, v.checked());
    }

    @Test
    void emptyChainVerifies() {
        assertTrue(HashChain.verify(List.of()).ok());
    }

    @Test
    void firstEntryLinksToGenesis() {
        assertEquals(HashChain.GENESIS, chain(1).getFirst().prevHash());
    }

    @Test
    void editedContentIsDetectedAtThatEntry() {
        List<AuditEntry> c = chain(10);
        AuditEntry e = c.get(4);
        AuditEntry tampered = new AuditEntry(e.id(), e.time(), e.actor(), e.actorName(), e.subject(),
                e.subjectName(), e.action(), e.before(), "forged", e.details(), e.prevHash(), e.hash());
        c.set(4, tampered);
        HashChain.Verification v = HashChain.verify(c);
        assertFalse(v.ok());
        assertEquals(5, v.brokenId());
        assertEquals("content", v.reason());
        assertEquals(4, v.checked());
    }

    @Test
    void rehashedEntryBreaksTheNextLink() {
        List<AuditEntry> c = chain(10);
        AuditEntry e = c.get(4);
        AuditEntry forged = HashChain.link(new AuditEntry(0, e.time(), e.actor(), e.actorName(), e.subject(),
                e.subjectName(), e.action(), e.before(), "forged", e.details(), "", ""), e.id(), e.prevHash());
        c.set(4, forged);
        HashChain.Verification v = HashChain.verify(c);
        assertEquals(6, v.brokenId());
        assertEquals("prev-hash", v.reason());
    }

    @Test
    void deletedEntryIsDetected() {
        List<AuditEntry> c = chain(10);
        c.remove(3);
        assertEquals(5, HashChain.verify(c).brokenId());
    }

    @Test
    void fieldBoundariesAreUnambiguous() {
        AuditEntry a = new AuditEntry(1, 1, "ab", "c", "", "", "X", "", "", "", "", "");
        AuditEntry b = new AuditEntry(1, 1, "a", "bc", "", "", "X", "", "", "", "", "");
        assertNotEquals(HashChain.hash(a, HashChain.GENESIS), HashChain.hash(b, HashChain.GENESIS));
    }

    @Test
    void hashIsDeterministicHex() {
        AuditEntry e = draft("A", "B");
        String h = HashChain.hash(e, HashChain.GENESIS);
        assertEquals(h, HashChain.hash(e, HashChain.GENESIS));
        assertTrue(h.matches("[0-9a-f]{64}"));
    }
}
