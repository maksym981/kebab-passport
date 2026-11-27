package net.kebabrepublic.passport.storage;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.audit.HashChain;
import net.kebabrepublic.passport.model.Passport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PassportNumberSequenceTest {

    private Database db;

    @BeforeEach
    void open() throws Exception {
        db = Database.open(null, Logger.getLogger("test"));
    }

    @AfterEach
    void close() {
        db.close();
    }

    private static Passport passport(UUID owner, long number) {
        Instant now = Instant.parse("2026-11-30T09:00:00Z");
        return new Passport(0, number, owner, "Player", LocalDate.of(2000, 1, 1), "male",
                LocalDate.of(2025, 5, 5), "mimozyr", now, null, "Clerk", now.plusSeconds(86400 * 90),
                false, null, null, null, now);
    }

    @Test
    void numbersAreSequentialAndUnique() throws Exception {
        List<CompletableFuture<Long>> futures = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            futures.add(db.transaction(Store::nextPassportNumber));
        }
        Set<Long> seen = new HashSet<>();
        for (CompletableFuture<Long> f : futures) {
            seen.add(f.get());
        }
        assertEquals(200, seen.size());
        for (long n = 1; n <= 200; n++) {
            assertTrue(seen.contains(n));
        }
    }

    @Test
    void numbersAreNotReusedAfterRevocation() throws Exception {
        UUID owner = UUID.randomUUID();
        long first = db.transaction(c -> {
            long n = Store.nextPassportNumber(c);
            long id = Store.insertPassport(c, passport(owner, n));
            Store.revokePassport(c, id, "Clerk", "test", Instant.now());
            return n;
        }).get();
        long second = db.transaction(c -> {
            long n = Store.nextPassportNumber(c);
            Store.insertPassport(c, passport(owner, n));
            return n;
        }).get();
        assertEquals(first + 1, second);
    }

    @Test
    void onlyOneNonRevokedPassportPerPlayer() throws Exception {
        UUID owner = UUID.randomUUID();
        db.transaction(c -> Store.insertPassport(c, passport(owner, Store.nextPassportNumber(c)))).get();
        Exception e = assertThrows(Exception.class, () ->
                db.transaction(c -> Store.insertPassport(c, passport(owner, Store.nextPassportNumber(c)))).get());
        assertTrue(e.getCause() instanceof SQLException);
        // The failed transaction rolled back, so its number was not consumed.
        assertEquals(2L, db.transaction(Store::nextPassportNumber).get());
    }

    @Test
    void auditLogIsAppendOnlyAndChained() throws Exception {
        for (int i = 0; i < 5; i++) {
            int n = i;
            db.transaction(c -> Store.appendAudit(c, new AuditEntry(0, 1000 + n, "a", "A", "s", "S",
                    "TEST", "", "v" + n, "", "", ""))).get();
        }
        List<AuditEntry> all = new ArrayList<>();
        db.submit(c -> {
            Store.forEachAudit(c, all::add);
            return null;
        }).get();
        assertEquals(5, all.size());
        assertTrue(HashChain.verify(all).ok());
        assertThrows(Exception.class, () -> db.submit(c -> c.createStatement()
                .executeUpdate("UPDATE audit_log SET after_value = 'x' WHERE id = 2")).get());
        assertThrows(Exception.class, () -> db.submit(c -> c.createStatement()
                .executeUpdate("DELETE FROM audit_log WHERE id = 2")).get());
    }

    @Test
    void skinPixelsRoundTrip() {
        int[][] px = new int[16][16];
        px[3][7] = 0xFF123456;
        px[15][15] = 0x80ABCDEF;
        int[][] back = Store.unpack(Store.pack(px));
        assertEquals(0xFF123456, back[3][7]);
        assertEquals(0x80ABCDEF, back[15][15]);
        assertEquals(16, back.length);
    }
}
