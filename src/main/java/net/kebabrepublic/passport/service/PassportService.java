package net.kebabrepublic.passport.service;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.model.Application;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkStatus;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.storage.Database;
import net.kebabrepublic.passport.storage.Store;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.Expiry;
import net.kebabrepublic.passport.util.PassportNumbers;

import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Passport state changes. Every change runs as one database transaction on the database thread
 * that re-reads the current state, validates it, writes it and appends the audit entry, so
 * concurrent clerks cannot produce inconsistent data. Results are then applied to the in-memory
 * cache of online players on the server thread.
 */
public final class PassportService {

    /** Side effects after a committed change, run on the server thread. */
    public interface Hooks {
        void residenceChanged(UUID owner, String ownerName, String oldCity, String newCity);

        void passportIssued(PassportRecord record, Actor clerk, boolean reissue, Passport replaced);

        void passportRevoked(Passport passport, Actor clerk, String reason);

        void markAdded(PassportRecord record, Mark mark, Actor actor);

        void markRemoved(PassportRecord record, Mark mark, Actor actor, String reason);

        void recordChanged(UUID owner);
    }

    private final Database db;
    private final Sync sync;
    private final Supplier<PluginConfig> config;
    private Hooks hooks;
    /** Current passport of online players; Optional.empty() = known to have none. */
    private final Map<UUID, Optional<PassportRecord>> cache = new ConcurrentHashMap<>();

    public PassportService(Database db, Sync sync, Supplier<PluginConfig> config) {
        this.db = db;
        this.sync = sync;
        this.config = config;
    }

    public void setHooks(Hooks hooks) {
        this.hooks = hooks;
    }

    public Database db() {
        return db;
    }

    // ------------------------------------------------------------------ cache

    /** Blocking load, only for async contexts such as AsyncPlayerPreLoginEvent. */
    public void loadBlocking(UUID owner) throws Exception {
        cache.put(owner, db.submit(c -> Store.currentRecord(c, owner)).get());
    }

    public CompletableFuture<Optional<PassportRecord>> load(UUID owner) {
        return db.submit(c -> Store.currentRecord(c, owner));
    }

    /** Reloads into the cache (for players already online on enable/reload). */
    public CompletableFuture<Void> refresh(UUID owner) {
        return load(owner).thenAcceptAsync(r -> cache.put(owner, r), sync);
    }

    public Optional<PassportRecord> cached(UUID owner) {
        Optional<PassportRecord> r = cache.get(owner);
        return r == null ? Optional.empty() : r;
    }

    public boolean isCached(UUID owner) {
        return cache.containsKey(owner);
    }

    public void evict(UUID owner) {
        cache.remove(owner);
    }

    /** Cached record if the player is online, otherwise loaded from the database. */
    public CompletableFuture<Optional<PassportRecord>> get(UUID owner) {
        Optional<PassportRecord> r = cache.get(owner);
        if (r != null) {
            return CompletableFuture.completedFuture(r);
        }
        return load(owner);
    }

    private void apply(UUID owner, PassportRecord record) {
        if (cache.containsKey(owner)) {
            cache.put(owner, Optional.ofNullable(record));
        }
        if (hooks != null) {
            hooks.recordChanged(owner);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AuditEntry audit(Actor actor, UUID subject, String subjectName, AuditAction action,
                                    String before, String after, String details) {
        return new AuditEntry(0, System.currentTimeMillis(), actor.id(), actor.name(),
                subject == null ? "" : subject.toString(), subjectName == null ? "" : subjectName,
                action.name(), before == null ? "" : before, after == null ? "" : after,
                details == null ? "" : details, "", "");
    }

    public static String summary(Passport p) {
        return "number=" + PassportNumbers.format(p.number())
                + "; birth=" + Dates.format(p.birthDate())
                + "; gender=" + p.gender()
                + "; firstDay=" + Dates.format(p.firstDay())
                + "; city=" + p.city()
                + "; expires=" + Dates.format(p.expiresAt())
                + "; revoked=" + p.revoked();
    }

    public static String summary(Mark m) {
        return "#" + m.id() + " " + m.type().key()
                + (m.target() != null ? " target=" + m.target() : "")
                + (m.text() != null ? " text=" + m.text() : "")
                + (m.expiresAt() != null ? " until=" + Dates.formatTime(m.expiresAt()) : "")
                + " status=" + m.status();
    }

    private static Passport requireActive(Connection c, UUID owner) throws Exception {
        return Store.activePassport(c, owner).orElseThrow(() -> new PassportException("error.no-passport"));
    }

    /** Appends an audit entry on its own (for inspections, violations, exports). */
    public CompletableFuture<AuditEntry> log(Actor actor, UUID subject, String subjectName, AuditAction action,
                                             String before, String after, String details) {
        return db.submit(c -> Store.appendAudit(c, audit(actor, subject, subjectName, action, before, after, details)));
    }

    // ------------------------------------------------------------------ applications

    public CompletableFuture<Boolean> submitApplication(UUID owner, String ownerName, LocalDate birth, String gender, String city) {
        Instant now = Instant.now();
        return db.transaction(c -> {
            if (Store.activePassport(c, owner).isPresent()) {
                throw new PassportException("apply.already-has-passport");
            }
            Optional<Application> existing = Store.application(c, owner);
            Application a = new Application(owner, ownerName, birth, gender, city,
                    existing.map(Application::createdAt).orElse(now), now);
            Store.upsertApplication(c, a);
            String after = "birth=" + Dates.format(birth) + "; gender=" + gender + "; city=" + city;
            String before = existing.map(e -> "birth=" + Dates.format(e.birthDate()) + "; gender=" + e.gender()
                    + "; city=" + e.city()).orElse("");
            Store.appendAudit(c, audit(new Actor(owner, ownerName), owner, ownerName,
                    existing.isPresent() ? AuditAction.APPLICATION_UPDATE : AuditAction.APPLICATION_SUBMIT,
                    before, after, ""));
            return existing.isPresent();
        });
    }

    public CompletableFuture<Optional<Application>> application(UUID owner) {
        return db.submit(c -> Store.application(c, owner));
    }

    public CompletableFuture<List<Application>> applications() {
        return db.submit(Store::allApplications);
    }

    public CompletableFuture<Boolean> cancelApplication(UUID owner, String ownerName) {
        return db.transaction(c -> {
            boolean removed = Store.deleteApplication(c, owner);
            if (removed) {
                Store.appendAudit(c, audit(new Actor(owner, ownerName), owner, ownerName,
                        AuditAction.APPLICATION_CANCEL, "", "", ""));
            }
            return removed;
        });
    }

    public CompletableFuture<Void> rejectApplication(Actor clerk, UUID owner, String ownerName, String reason, String office) {
        return db.transaction(c -> {
            Application a = Store.application(c, owner).orElseThrow(() -> new PassportException("issue.no-application"));
            Store.deleteApplication(c, owner);
            Store.appendAudit(c, audit(clerk, owner, ownerName, AuditAction.APPLICATION_REJECT,
                    "birth=" + Dates.format(a.birthDate()) + "; gender=" + a.gender() + "; city=" + a.city(), "",
                    "reason=" + reason + "; office=" + office));
            return null;
        });
    }

    // ------------------------------------------------------------------ issue / renew / revoke / reissue

    /**
     * Approves the pending application. {@code expectedUpdatedAt} guards against approving an
     * application that the citizen edited after the clerk opened it.
     */
    public CompletableFuture<PassportRecord> issue(Actor clerk, UUID owner, String ownerName, LocalDate firstDay,
                                                   Instant expectedUpdatedAt, String office) {
        Instant now = Instant.now();
        int months = config.get().validityMonths;
        return db.transaction(c -> {
            Application a = Store.application(c, owner).orElseThrow(() -> new PassportException("issue.no-application"));
            if (expectedUpdatedAt != null && !a.updatedAt().equals(expectedUpdatedAt)) {
                throw new PassportException("issue.application-changed");
            }
            if (Store.activePassport(c, owner).isPresent()) {
                throw new PassportException("issue.already-has-passport");
            }
            long number = Store.nextPassportNumber(c);
            Passport draft = new Passport(0, number, owner, ownerName, a.birthDate(), a.gender(), firstDay, a.city(),
                    now, clerk.uuid(), clerk.name(), Expiry.expiresAt(now, months), false, null, null, null, now);
            long id = Store.insertPassport(c, draft);
            Store.insertMark(c, new Mark(0, id, MarkType.RESIDENCE, a.city(), null, clerk.uuid(), clerk.name(), now,
                    null, MarkStatus.ACTIVE, null, null, null));
            Store.deleteApplication(c, owner);
            PassportRecord rec = Store.recordById(c, id).orElseThrow();
            Store.appendAudit(c, audit(clerk, owner, ownerName, AuditAction.PASSPORT_ISSUE, "",
                    summary(rec.passport()), "office=" + office));
            return rec;
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            if (hooks != null) {
                hooks.residenceChanged(owner, ownerName, null, rec.passport().city());
                hooks.passportIssued(rec, clerk, false, null);
            }
            return rec;
        }, sync);
    }

    public CompletableFuture<PassportRecord> renew(Actor clerk, UUID owner, String office) {
        Instant now = Instant.now();
        int months = config.get().validityMonths;
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            Instant exp = Expiry.expiresAt(now, months);
            Store.updatePassportField(c, p.id(), "expires_at", exp, now);
            Store.appendAudit(c, audit(clerk, owner, p.ownerName(), AuditAction.PASSPORT_RENEW,
                    "expires=" + Dates.format(p.expiresAt()), "expires=" + Dates.format(exp), "office=" + office));
            return Store.recordById(c, p.id()).orElseThrow();
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            return rec;
        }, sync);
    }

    public CompletableFuture<PassportRecord> revoke(Actor clerk, UUID owner, String reason, String office) {
        Instant now = Instant.now();
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            Store.revokePassport(c, p.id(), clerk.name(), reason, now);
            PassportRecord rec = Store.recordById(c, p.id()).orElseThrow();
            Store.appendAudit(c, audit(clerk, owner, p.ownerName(), AuditAction.PASSPORT_REVOKE,
                    summary(p), summary(rec.passport()), "reason=" + reason + "; office=" + office));
            return rec;
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            if (hooks != null) {
                hooks.passportRevoked(rec.passport(), clerk, reason);
            }
            return rec;
        }, sync);
    }

    /** Revokes the current passport and issues a new number with the same data and active marks. */
    public CompletableFuture<PassportRecord> reissue(Actor clerk, UUID owner, String office) {
        Instant now = Instant.now();
        int months = config.get().validityMonths;
        Passport[] old = new Passport[1];
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            old[0] = p;
            List<Mark> marks = Store.marks(c, p.id());
            Store.revokePassport(c, p.id(), clerk.name(), "reissue", now);
            long number = Store.nextPassportNumber(c);
            Passport draft = new Passport(0, number, owner, p.ownerName(), p.birthDate(), p.gender(), p.firstDay(),
                    p.city(), now, clerk.uuid(), clerk.name(), Expiry.expiresAt(now, months), false, null, null, null, now);
            long id = Store.insertPassport(c, draft);
            for (Mark m : marks) {
                if (m.isActive(now)) {
                    Store.insertMark(c, m.withPassportId(id));
                    Store.setMarkStatus(c, m.id(), MarkStatus.REPLACED, clerk.name(), "reissue", now);
                }
            }
            PassportRecord rec = Store.recordById(c, id).orElseThrow();
            Store.appendAudit(c, audit(clerk, owner, p.ownerName(), AuditAction.PASSPORT_REISSUE,
                    summary(p), summary(rec.passport()), "office=" + office));
            return rec;
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            if (hooks != null) {
                hooks.passportIssued(rec, clerk, true, old[0]);
            }
            return rec;
        }, sync);
    }

    // ------------------------------------------------------------------ edits

    public enum Field {
        BIRTHDATE("birth_date"), GENDER("gender"), FIRSTDAY("first_day");

        public final String column;

        Field(String column) {
            this.column = column;
        }
    }

    public CompletableFuture<PassportRecord> edit(Actor clerk, UUID owner, Field field, Object value, String office) {
        Instant now = Instant.now();
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            String before = switch (field) {
                case BIRTHDATE -> Dates.format(p.birthDate());
                case GENDER -> p.gender();
                case FIRSTDAY -> Dates.format(p.firstDay());
            };
            Store.updatePassportField(c, p.id(), field.column, value, now);
            String after = value instanceof LocalDate d ? Dates.format(d) : String.valueOf(value);
            Store.appendAudit(c, audit(clerk, owner, p.ownerName(), AuditAction.PASSPORT_EDIT,
                    field.name().toLowerCase() + "=" + before, field.name().toLowerCase() + "=" + after,
                    "office=" + office));
            return Store.recordById(c, p.id()).orElseThrow();
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            return rec;
        }, sync);
    }

    public CompletableFuture<PassportRecord> setResidence(Actor clerk, UUID owner, String city, String office) {
        Instant now = Instant.now();
        String[] oldCity = new String[1];
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            if (p.city().equalsIgnoreCase(city)) {
                throw new PassportException("residence.same-city");
            }
            oldCity[0] = p.city();
            for (Mark m : Store.marks(c, p.id())) {
                if (m.type() == MarkType.RESIDENCE && m.status() == MarkStatus.ACTIVE) {
                    Store.setMarkStatus(c, m.id(), MarkStatus.REPLACED, clerk.name(), "residence change", now);
                }
            }
            Store.insertMark(c, new Mark(0, p.id(), MarkType.RESIDENCE, city, null, clerk.uuid(), clerk.name(), now,
                    null, MarkStatus.ACTIVE, null, null, null));
            Store.updatePassportField(c, p.id(), "city", city, now);
            Store.appendAudit(c, audit(clerk, owner, p.ownerName(), AuditAction.RESIDENCE_CHANGE,
                    "city=" + p.city(), "city=" + city, "office=" + office));
            return Store.recordById(c, p.id()).orElseThrow();
        }).thenApplyAsync(rec -> {
            apply(owner, rec);
            if (hooks != null) {
                hooks.residenceChanged(owner, rec.passport().ownerName(), oldCity[0], city);
            }
            return rec;
        }, sync);
    }

    // ------------------------------------------------------------------ marks

    public record MarkResult(PassportRecord record, Mark mark) {
    }

    /** Adds a mark. A new permit or ban for a territory replaces the existing active one. */
    public CompletableFuture<MarkResult> addMark(Actor actor, UUID owner, MarkType type, String target, String text,
                                                 Instant expiresAt) {
        if (type == MarkType.RESIDENCE) {
            throw new IllegalArgumentException("Use setResidence for residence marks");
        }
        Instant now = Instant.now();
        return db.transaction(c -> {
            Passport p = requireActive(c, owner);
            if (type.targetsTerritory()) {
                for (Mark m : Store.marks(c, p.id())) {
                    if (m.type() == type && m.isActive(now) && target.equalsIgnoreCase(m.target())) {
                        Store.setMarkStatus(c, m.id(), MarkStatus.REPLACED, actor.name(), "replaced", now);
                    }
                }
            }
            long id = Store.insertMark(c, new Mark(0, p.id(), type, target, text, actor.uuid(), actor.name(), now,
                    expiresAt, MarkStatus.ACTIVE, null, null, null));
            Mark mark = Store.markById(c, id).orElseThrow();
            Store.appendAudit(c, audit(actor, owner, p.ownerName(), AuditAction.MARK_ADD, "", summary(mark), ""));
            return new MarkResult(Store.recordById(c, p.id()).orElseThrow(), mark);
        }).thenApplyAsync(res -> {
            apply(owner, res.record());
            if (hooks != null) {
                hooks.markAdded(res.record(), res.mark(), actor);
            }
            return res;
        }, sync);
    }

    /**
     * Removes an active mark. {@code allowed} lets the caller enforce per-type permissions (for
     * example a mayor may only remove permits of their own territory) against the stored mark.
     */
    public CompletableFuture<MarkResult> removeMark(Actor actor, UUID owner, long markId, String reason,
                                                    java.util.function.Predicate<Mark> allowed) {
        Instant now = Instant.now();
        return db.transaction(c -> {
            Passport p = Store.currentPassport(c, owner).orElseThrow(() -> new PassportException("error.no-passport"));
            Mark m = Store.markById(c, markId).orElseThrow(() -> new PassportException("mark.not-found", "id", markId));
            if (m.passportId() != p.id()) {
                throw new PassportException("mark.not-found", "id", markId);
            }
            if (m.type() == MarkType.RESIDENCE) {
                throw new PassportException("mark.residence-not-removable");
            }
            if (m.status() != MarkStatus.ACTIVE) {
                throw new PassportException("mark.not-active", "id", markId);
            }
            if (!allowed.test(m)) {
                throw new PassportException("error.no-permission");
            }
            Store.setMarkStatus(c, m.id(), MarkStatus.REMOVED, actor.name(), reason, now);
            Mark after = Store.markById(c, markId).orElseThrow();
            Store.appendAudit(c, audit(actor, owner, p.ownerName(), AuditAction.MARK_REMOVE, summary(m), summary(after),
                    "reason=" + reason));
            return new MarkResult(Store.recordById(c, p.id()).orElseThrow(), after);
        }).thenApplyAsync(res -> {
            apply(owner, res.record());
            if (hooks != null) {
                hooks.markRemoved(res.record(), res.mark(), actor, reason);
            }
            return res;
        }, sync);
    }

    /** One expired mark, as announced by the periodic sweep. */
    public record ExpiredMark(long id, MarkType type, String target, String text, UUID owner, String ownerName) {
    }

    /** Claims marks that expired since the last sweep and logs them. */
    public CompletableFuture<List<ExpiredMark>> claimExpiredMarks() {
        Instant now = Instant.now();
        return db.transaction(c -> {
            List<ExpiredMark> out = new java.util.ArrayList<>();
            for (Object[] row : Store.claimExpiredMarks(c, now)) {
                ExpiredMark e = new ExpiredMark((Long) row[0], (MarkType) row[1], (String) row[2], (String) row[3],
                        (UUID) row[4], (String) row[5]);
                Store.appendAudit(c, audit(Actor.SYSTEM, e.owner(), e.ownerName(), AuditAction.MARK_EXPIRE,
                        "#" + e.id() + " " + e.type().key() + (e.target() != null ? " target=" + e.target() : ""),
                        "expired", ""));
                out.add(e);
            }
            return out;
        }).thenApplyAsync(list -> {
            for (ExpiredMark e : list) {
                if (cache.containsKey(e.owner())) {
                    refresh(e.owner());
                }
            }
            return list;
        }, sync);
    }

    public CompletableFuture<List<String[]>> holders(MarkType type, String target) {
        return db.submit(c -> Store.holders(c, type, target, Instant.now()));
    }

    // ------------------------------------------------------------------ names

    public void updateName(UUID owner, String name) {
        db.submit(c -> {
            Store.updateOwnerName(c, owner, name);
            return null;
        }).thenRunAsync(() -> {
            if (cache.containsKey(owner)) {
                refresh(owner);
            }
        }, sync);
    }

    public CompletableFuture<Optional<UUID>> ownerByName(String name) {
        return db.submit(c -> Store.ownerByName(c, name));
    }

    public CompletableFuture<Optional<PassportRecord>> byNumber(long number) {
        return db.submit(c -> {
            Optional<Passport> p = Store.passportByNumber(c, number);
            if (p.isEmpty()) {
                return Optional.<PassportRecord>empty();
            }
            return Store.recordById(c, p.get().id());
        });
    }
}
