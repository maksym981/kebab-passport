package net.kebabrepublic.passport.storage;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.audit.HashChain;
import net.kebabrepublic.passport.model.Application;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkStatus;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.model.PassportRecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * All SQL lives here. Methods take the connection and must only be called on the database
 * thread (see {@link Database}).
 */
public final class Store {

    private Store() {
    }

    // ---------------------------------------------------------------- sequences

    /** Next passport number. Numbers are never reused, even if a passport is revoked. */
    public static long nextPassportNumber(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE sequences SET value = value + 1 WHERE name = 'passport_number'")) {
            if (ps.executeUpdate() != 1) {
                throw new SQLException("passport_number sequence missing");
            }
        }
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT value FROM sequences WHERE name = 'passport_number'")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    // ---------------------------------------------------------------- passports

    private static final String PASSPORT_COLS = "id, number, owner, owner_name, birth_date, gender, first_day, city, "
            + "issued_at, issued_by, issued_by_name, expires_at, revoked, revoked_at, revoked_by_name, revoked_reason, updated_at";

    public static long insertPassport(Connection c, Passport p) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO passports(number, owner, owner_name, birth_date, gender, first_day, city, issued_at, "
                        + "issued_by, issued_by_name, expires_at, revoked, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, p.number());
            ps.setString(2, p.owner().toString());
            ps.setString(3, p.ownerName());
            ps.setString(4, p.birthDate().toString());
            ps.setString(5, p.gender());
            ps.setString(6, p.firstDay().toString());
            ps.setString(7, p.city());
            ps.setLong(8, p.issuedAt().toEpochMilli());
            setUuid(ps, 9, p.issuedBy());
            ps.setString(10, p.issuedByName());
            ps.setLong(11, p.expiresAt().toEpochMilli());
            ps.setLong(12, p.updatedAt().toEpochMilli());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public static Optional<Passport> passportById(Connection c, long id) throws SQLException {
        return queryOnePassport(c, "SELECT " + PASSPORT_COLS + " FROM passports WHERE id = ?", ps -> ps.setLong(1, id));
    }

    public static Optional<Passport> passportByNumber(Connection c, long number) throws SQLException {
        return queryOnePassport(c, "SELECT " + PASSPORT_COLS + " FROM passports WHERE number = ?", ps -> ps.setLong(1, number));
    }

    /** The non-revoked passport, or else the most recent revoked one. */
    public static Optional<Passport> currentPassport(Connection c, UUID owner) throws SQLException {
        return queryOnePassport(c, "SELECT " + PASSPORT_COLS + " FROM passports WHERE owner = ? "
                + "ORDER BY revoked ASC, id DESC LIMIT 1", ps -> ps.setString(1, owner.toString()));
    }

    public static Optional<Passport> activePassport(Connection c, UUID owner) throws SQLException {
        return queryOnePassport(c, "SELECT " + PASSPORT_COLS + " FROM passports WHERE owner = ? AND revoked = 0",
                ps -> ps.setString(1, owner.toString()));
    }

    /** Resolves a player by the last known name stored in their passport. */
    public static Optional<UUID> ownerByName(Connection c, String name) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT owner FROM passports WHERE owner_name = ? COLLATE NOCASE ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(UUID.fromString(rs.getString(1))) : Optional.empty();
            }
        }
    }

    public static List<String> knownOwnerNames(Connection c) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DISTINCT owner_name FROM passports WHERE revoked = 0 ORDER BY owner_name")) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    public static void updateOwnerName(Connection c, UUID owner, String name) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE passports SET owner_name = ? WHERE owner = ? AND owner_name <> ?")) {
            ps.setString(1, name);
            ps.setString(2, owner.toString());
            ps.setString(3, name);
            ps.executeUpdate();
        }
    }

    /** Updates a single editable column. Column names are whitelisted. */
    public static void updatePassportField(Connection c, long passportId, String column, Object value, Instant now)
            throws SQLException {
        String col = switch (column) {
            case "birth_date", "gender", "first_day", "city" -> column;
            case "expires_at" -> column;
            default -> throw new IllegalArgumentException("Not editable: " + column);
        };
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE passports SET " + col + " = ?, updated_at = ? WHERE id = ?")) {
            if (value instanceof Instant i) {
                ps.setLong(1, i.toEpochMilli());
            } else {
                ps.setString(1, value.toString());
            }
            ps.setLong(2, now.toEpochMilli());
            ps.setLong(3, passportId);
            ps.executeUpdate();
        }
    }

    public static void revokePassport(Connection c, long passportId, String byName, String reason, Instant now)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE passports SET revoked = 1, revoked_at = ?, revoked_by_name = ?, revoked_reason = ?, updated_at = ? "
                        + "WHERE id = ? AND revoked = 0")) {
            ps.setLong(1, now.toEpochMilli());
            ps.setString(2, byName);
            ps.setString(3, reason);
            ps.setLong(4, now.toEpochMilli());
            ps.setLong(5, passportId);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("Passport " + passportId + " is already revoked");
            }
        }
    }

    public static Optional<PassportRecord> currentRecord(Connection c, UUID owner) throws SQLException {
        Optional<Passport> p = currentPassport(c, owner);
        if (p.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new PassportRecord(p.get(), marks(c, p.get().id())));
    }

    public static Optional<PassportRecord> recordById(Connection c, long passportId) throws SQLException {
        Optional<Passport> p = passportById(c, passportId);
        if (p.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new PassportRecord(p.get(), marks(c, passportId)));
    }

    // ---------------------------------------------------------------- marks

    private static final String MARK_COLS = "id, passport_id, type, target, text, issuer, issuer_name, issued_at, "
            + "expires_at, status, removed_at, removed_by_name, removed_reason";

    public static long insertMark(Connection c, Mark m) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO marks(passport_id, type, target, text, issuer, issuer_name, issued_at, expires_at, status) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, m.passportId());
            ps.setString(2, m.type().name());
            ps.setString(3, m.target());
            ps.setString(4, m.text());
            setUuid(ps, 5, m.issuer());
            ps.setString(6, m.issuerName());
            ps.setLong(7, m.issuedAt().toEpochMilli());
            setInstant(ps, 8, m.expiresAt());
            ps.setString(9, m.status().name());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public static List<Mark> marks(Connection c, long passportId) throws SQLException {
        List<Mark> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT " + MARK_COLS + " FROM marks WHERE passport_id = ? ORDER BY id")) {
            ps.setLong(1, passportId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(readMark(rs));
                }
            }
        }
        return out;
    }

    public static Optional<Mark> markById(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT " + MARK_COLS + " FROM marks WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readMark(rs)) : Optional.empty();
            }
        }
    }

    public static void setMarkStatus(Connection c, long markId, MarkStatus status, String byName, String reason, Instant now)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE marks SET status = ?, removed_at = ?, removed_by_name = ?, removed_reason = ? WHERE id = ? AND status = 'ACTIVE'")) {
            ps.setString(1, status.name());
            ps.setLong(2, now.toEpochMilli());
            ps.setString(3, byName);
            ps.setString(4, reason);
            ps.setLong(5, markId);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("Mark " + markId + " is not active");
            }
        }
    }

    /** Holders of active, unexpired marks of a type for a target (for mayors' permit lists). */
    public static List<String[]> holders(Connection c, MarkType type, String target, Instant now) throws SQLException {
        List<String[]> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT p.owner_name, m.id, m.expires_at, p.revoked, p.expires_at FROM marks m JOIN passports p ON p.id = m.passport_id "
                        + "WHERE m.type = ? AND m.target = ? COLLATE NOCASE AND m.status = 'ACTIVE' "
                        + "AND (m.expires_at IS NULL OR m.expires_at > ?) ORDER BY p.owner_name")) {
            ps.setString(1, type.name());
            ps.setString(2, target);
            ps.setLong(3, now.toEpochMilli());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long exp = rs.getLong(3);
                    boolean noExp = rs.wasNull();
                    boolean passportOk = rs.getInt(4) == 0 && rs.getLong(5) > now.toEpochMilli();
                    out.add(new String[]{rs.getString(1), Long.toString(rs.getLong(2)),
                            noExp ? "" : Long.toString(exp), Boolean.toString(passportOk)});
                }
            }
        }
        return out;
    }

    /** Active marks whose expiry passed and that have not yet been announced. Marks them handled. */
    public static List<Object[]> claimExpiredMarks(Connection c, Instant now) throws SQLException {
        List<Object[]> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT m.id, m.type, m.target, m.text, p.owner, p.owner_name FROM marks m JOIN passports p ON p.id = m.passport_id "
                        + "WHERE m.status = 'ACTIVE' AND m.expiry_handled = 0 AND m.expires_at IS NOT NULL AND m.expires_at <= ?")) {
            ps.setLong(1, now.toEpochMilli());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Object[]{rs.getLong(1), MarkType.valueOf(rs.getString(2)), rs.getString(3),
                            rs.getString(4), UUID.fromString(rs.getString(5)), rs.getString(6)});
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE marks SET expiry_handled = 1 WHERE id = ?")) {
            for (Object[] row : out) {
                ps.setLong(1, (Long) row[0]);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        return out;
    }

    private static Mark readMark(ResultSet rs) throws SQLException {
        return new Mark(
                rs.getLong(1), rs.getLong(2), MarkType.valueOf(rs.getString(3)), rs.getString(4), rs.getString(5),
                getUuid(rs, 6), rs.getString(7), Instant.ofEpochMilli(rs.getLong(8)), getInstant(rs, 9),
                MarkStatus.valueOf(rs.getString(10)), getInstant(rs, 11), rs.getString(12), rs.getString(13));
    }

    // ---------------------------------------------------------------- applications

    public static void upsertApplication(Connection c, Application a) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO applications(owner, owner_name, birth_date, gender, city, created_at, updated_at) VALUES (?,?,?,?,?,?,?) "
                        + "ON CONFLICT(owner) DO UPDATE SET owner_name = excluded.owner_name, birth_date = excluded.birth_date, "
                        + "gender = excluded.gender, city = excluded.city, updated_at = excluded.updated_at")) {
            ps.setString(1, a.owner().toString());
            ps.setString(2, a.ownerName());
            ps.setString(3, a.birthDate().toString());
            ps.setString(4, a.gender());
            ps.setString(5, a.city());
            ps.setLong(6, a.createdAt().toEpochMilli());
            ps.setLong(7, a.updatedAt().toEpochMilli());
            ps.executeUpdate();
        }
    }

    public static Optional<Application> application(Connection c, UUID owner) throws SQLException {
        List<Application> l = applications(c, "WHERE owner = ?", ps -> ps.setString(1, owner.toString()));
        return l.isEmpty() ? Optional.empty() : Optional.of(l.getFirst());
    }

    public static List<Application> allApplications(Connection c) throws SQLException {
        return applications(c, "ORDER BY created_at", ps -> {
        });
    }

    public static boolean deleteApplication(Connection c, UUID owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM applications WHERE owner = ?")) {
            ps.setString(1, owner.toString());
            return ps.executeUpdate() > 0;
        }
    }

    private static List<Application> applications(Connection c, String where, Binder b) throws SQLException {
        List<Application> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT owner, owner_name, birth_date, gender, city, created_at, updated_at FROM applications " + where)) {
            b.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Application(UUID.fromString(rs.getString(1)), rs.getString(2),
                            LocalDate.parse(rs.getString(3)), rs.getString(4), rs.getString(5),
                            Instant.ofEpochMilli(rs.getLong(6)), Instant.ofEpochMilli(rs.getLong(7))));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- audit log

    private static final String AUDIT_COLS = "id, time, actor, actor_name, subject, subject_name, action, "
            + "before_value, after_value, details, prev_hash, hash";

    public static String lastAuditHash(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT hash FROM audit_log ORDER BY id DESC LIMIT 1")) {
            return rs.next() ? rs.getString(1) : HashChain.GENESIS;
        }
    }

    public static long lastAuditId(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM audit_log")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Appends one entry, chaining it to the current last entry. */
    public static AuditEntry appendAudit(Connection c, AuditEntry draft) throws SQLException {
        long id = lastAuditId(c) + 1;
        AuditEntry e = HashChain.link(draft, id, lastAuditHash(c));
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO audit_log(" + AUDIT_COLS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, e.id());
            ps.setLong(2, e.time());
            ps.setString(3, nz(e.actor()));
            ps.setString(4, nz(e.actorName()));
            ps.setString(5, nz(e.subject()));
            ps.setString(6, nz(e.subjectName()));
            ps.setString(7, nz(e.action()));
            ps.setString(8, nz(e.before()));
            ps.setString(9, nz(e.after()));
            ps.setString(10, nz(e.details()));
            ps.setString(11, e.prevHash());
            ps.setString(12, e.hash());
            ps.executeUpdate();
        }
        return e;
    }

    /** Page of entries, newest first, optionally filtered by subject UUID or a details match. */
    public static List<AuditEntry> auditPage(Connection c, String subject, String detailsLike, int page, int pageSize)
            throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT " + AUDIT_COLS + " FROM audit_log");
        List<String> args = new ArrayList<>();
        if (subject != null && detailsLike != null) {
            sql.append(" WHERE subject = ? OR details LIKE ?");
            args.add(subject);
            args.add(detailsLike);
        } else if (subject != null) {
            sql.append(" WHERE subject = ?");
            args.add(subject);
        } else if (detailsLike != null) {
            sql.append(" WHERE details LIKE ?");
            args.add(detailsLike);
        }
        sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?");
        List<AuditEntry> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            for (String a : args) {
                ps.setString(i++, a);
            }
            ps.setInt(i++, pageSize);
            ps.setInt(i, Math.max(0, page - 1) * pageSize);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(readAudit(rs));
                }
            }
        }
        return out;
    }

    /** Streams the whole log in id order. Return false from the consumer to stop. */
    public static void forEachAudit(Connection c, Predicate<AuditEntry> consumer) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.setFetchSize(500);
            try (ResultSet rs = st.executeQuery("SELECT " + AUDIT_COLS + " FROM audit_log ORDER BY id")) {
                while (rs.next()) {
                    if (!consumer.test(readAudit(rs))) {
                        return;
                    }
                }
            }
        }
    }

    private static AuditEntry readAudit(ResultSet rs) throws SQLException {
        return new AuditEntry(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                rs.getString(11), rs.getString(12));
    }

    // ---------------------------------------------------------------- skins

    public record SkinRow(String textureHash, boolean slim, int[][] pixels) {
    }

    public static Optional<SkinRow> skin(Connection c, UUID owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT texture_hash, slim, pixels FROM skins WHERE owner = ?")) {
            ps.setString(1, owner.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new SkinRow(rs.getString(1), rs.getInt(2) != 0, unpack(rs.getBytes(3))));
            }
        }
    }

    public static void saveSkin(Connection c, UUID owner, SkinRow row, Instant now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO skins(owner, texture_hash, slim, pixels, updated_at) VALUES (?,?,?,?,?) "
                        + "ON CONFLICT(owner) DO UPDATE SET texture_hash = excluded.texture_hash, slim = excluded.slim, "
                        + "pixels = excluded.pixels, updated_at = excluded.updated_at")) {
            ps.setString(1, owner.toString());
            ps.setString(2, row.textureHash());
            ps.setInt(3, row.slim() ? 1 : 0);
            ps.setBytes(4, pack(row.pixels()));
            ps.setLong(5, now.toEpochMilli());
            ps.executeUpdate();
        }
    }

    static byte[] pack(int[][] px) {
        int h = px.length;
        int w = h == 0 ? 0 : px[0].length;
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(2 + w * h * 4);
        buf.put((byte) w).put((byte) h);
        for (int[] row : px) {
            for (int v : row) {
                buf.putInt(v);
            }
        }
        return buf.array();
    }

    static int[][] unpack(byte[] data) {
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(data);
        int w = buf.get() & 0xFF;
        int h = buf.get() & 0xFF;
        int[][] px = new int[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                px[y][x] = buf.getInt();
            }
        }
        return px;
    }

    // ---------------------------------------------------------------- helpers

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private static Optional<Passport> queryOnePassport(Connection c, String sql, Binder b) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            b.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readPassport(rs)) : Optional.empty();
            }
        }
    }

    private static Passport readPassport(ResultSet rs) throws SQLException {
        return new Passport(
                rs.getLong(1), rs.getLong(2), UUID.fromString(rs.getString(3)), rs.getString(4),
                LocalDate.parse(rs.getString(5)), rs.getString(6), LocalDate.parse(rs.getString(7)), rs.getString(8),
                Instant.ofEpochMilli(rs.getLong(9)), getUuid(rs, 10), rs.getString(11),
                Instant.ofEpochMilli(rs.getLong(12)), rs.getInt(13) != 0, getInstant(rs, 14), rs.getString(15),
                rs.getString(16), Instant.ofEpochMilli(rs.getLong(17)));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static void setUuid(PreparedStatement ps, int i, UUID u) throws SQLException {
        if (u == null) {
            ps.setNull(i, Types.VARCHAR);
        } else {
            ps.setString(i, u.toString());
        }
    }

    private static UUID getUuid(ResultSet rs, int i) throws SQLException {
        String s = rs.getString(i);
        return s == null ? null : UUID.fromString(s);
    }

    private static void setInstant(PreparedStatement ps, int i, Instant t) throws SQLException {
        if (t == null) {
            ps.setNull(i, Types.INTEGER);
        } else {
            ps.setLong(i, t.toEpochMilli());
        }
    }

    private static Instant getInstant(ResultSet rs, int i) throws SQLException {
        long v = rs.getLong(i);
        return rs.wasNull() ? null : Instant.ofEpochMilli(v);
    }
}
