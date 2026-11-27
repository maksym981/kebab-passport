package net.kebabrepublic.passport.service;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.audit.HashChain;
import net.kebabrepublic.passport.storage.Database;
import net.kebabrepublic.passport.storage.Store;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Read-only access to the audit log. There is deliberately no way to edit or delete entries. */
public final class AuditService {

    private final Database db;
    private final Path dataFolder;

    public AuditService(Database db, Path dataFolder) {
        this.db = db;
        this.dataFolder = dataFolder;
    }

    public CompletableFuture<List<AuditEntry>> page(String subjectUuid, String detailsLike, int page, int pageSize) {
        return db.submit(c -> Store.auditPage(c, subjectUuid, detailsLike, page, pageSize));
    }

    public CompletableFuture<HashChain.Verification> verify() {
        return db.submit(c -> {
            HashChain.Verifier v = new HashChain.Verifier();
            Store.forEachAudit(c, v::accept);
            return v.result();
        });
    }

    /** Writes the whole log as CSV into the plugin folder; returns the file name and row count. */
    public CompletableFuture<String[]> export() {
        return db.submit(c -> {
            String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now());
            Path dir = dataFolder.resolve("exports");
            Files.createDirectories(dir);
            Path file = dir.resolve("audit-" + stamp + ".csv");
            long[] rows = {0};
            try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                w.write("id,time_utc,actor,actor_name,subject,subject_name,action,before,after,details,prev_hash,hash\n");
                Store.forEachAudit(c, e -> {
                    try {
                        w.write(csv(e));
                        rows[0]++;
                        return true;
                    } catch (java.io.IOException ex) {
                        throw new java.io.UncheckedIOException(ex);
                    }
                });
            }
            return new String[]{dataFolder.relativize(file).toString(), Long.toString(rows[0])};
        });
    }

    private static String csv(AuditEntry e) {
        return String.join(",",
                Long.toString(e.id()),
                Instant.ofEpochMilli(e.time()).toString(),
                q(e.actor()), q(e.actorName()), q(e.subject()), q(e.subjectName()), q(e.action()),
                q(e.before()), q(e.after()), q(e.details()), e.prevHash(), e.hash()) + "\n";
    }

    private static String q(String s) {
        String v = s == null ? "" : s;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
