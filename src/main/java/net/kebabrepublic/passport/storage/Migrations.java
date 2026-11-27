package net.kebabrepublic.passport.storage;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.logging.Logger;

/**
 * Schema versioning via {@code PRAGMA user_version}. Each migration runs once, in order, inside a
 * transaction. Never edit a released migration; append a new one instead.
 */
final class Migrations {

    private static final List<String[]> STEPS = List.<String[]>of(
            // v1: initial schema
            new String[]{
                    """
                    CREATE TABLE sequences (
                        name  TEXT PRIMARY KEY,
                        value INTEGER NOT NULL
                    )""",
                    "INSERT INTO sequences(name, value) VALUES ('passport_number', 0)",
                    """
                    CREATE TABLE passports (
                        id               INTEGER PRIMARY KEY AUTOINCREMENT,
                        number           INTEGER NOT NULL UNIQUE,
                        owner            TEXT    NOT NULL,
                        owner_name       TEXT    NOT NULL,
                        birth_date       TEXT    NOT NULL,
                        gender           TEXT    NOT NULL,
                        first_day        TEXT    NOT NULL,
                        city             TEXT    NOT NULL,
                        issued_at        INTEGER NOT NULL,
                        issued_by        TEXT,
                        issued_by_name   TEXT    NOT NULL,
                        expires_at       INTEGER NOT NULL,
                        revoked          INTEGER NOT NULL DEFAULT 0,
                        revoked_at       INTEGER,
                        revoked_by_name  TEXT,
                        revoked_reason   TEXT,
                        updated_at       INTEGER NOT NULL
                    )""",
                    "CREATE INDEX idx_passports_owner ON passports(owner)",
                    "CREATE INDEX idx_passports_owner_name ON passports(owner_name COLLATE NOCASE)",
                    // At most one non-revoked passport per player, enforced by the database.
                    "CREATE UNIQUE INDEX idx_passports_one_active ON passports(owner) WHERE revoked = 0",
                    """
                    CREATE TABLE marks (
                        id               INTEGER PRIMARY KEY AUTOINCREMENT,
                        passport_id      INTEGER NOT NULL REFERENCES passports(id),
                        type             TEXT    NOT NULL,
                        target           TEXT,
                        text             TEXT,
                        issuer           TEXT,
                        issuer_name      TEXT    NOT NULL,
                        issued_at        INTEGER NOT NULL,
                        expires_at       INTEGER,
                        status           TEXT    NOT NULL,
                        removed_at       INTEGER,
                        removed_by_name  TEXT,
                        removed_reason   TEXT,
                        expiry_handled   INTEGER NOT NULL DEFAULT 0
                    )""",
                    "CREATE INDEX idx_marks_passport ON marks(passport_id)",
                    "CREATE INDEX idx_marks_target ON marks(type, target, status)",
                    """
                    CREATE TABLE applications (
                        owner       TEXT PRIMARY KEY,
                        owner_name  TEXT    NOT NULL,
                        birth_date  TEXT    NOT NULL,
                        gender      TEXT    NOT NULL,
                        city        TEXT    NOT NULL,
                        created_at  INTEGER NOT NULL,
                        updated_at  INTEGER NOT NULL
                    )""",
                    """
                    CREATE TABLE audit_log (
                        id            INTEGER PRIMARY KEY,
                        time          INTEGER NOT NULL,
                        actor         TEXT    NOT NULL,
                        actor_name    TEXT    NOT NULL,
                        subject       TEXT    NOT NULL,
                        subject_name  TEXT    NOT NULL,
                        action        TEXT    NOT NULL,
                        before_value  TEXT    NOT NULL,
                        after_value   TEXT    NOT NULL,
                        details       TEXT    NOT NULL,
                        prev_hash     TEXT    NOT NULL,
                        hash          TEXT    NOT NULL
                    )""",
                    "CREATE INDEX idx_audit_subject ON audit_log(subject)",
                    // The log is append-only: refuse updates and deletes at the database level too.
                    """
                    CREATE TRIGGER audit_no_update BEFORE UPDATE ON audit_log
                    BEGIN SELECT RAISE(ABORT, 'audit log is append-only'); END""",
                    """
                    CREATE TRIGGER audit_no_delete BEFORE DELETE ON audit_log
                    BEGIN SELECT RAISE(ABORT, 'audit log is append-only'); END""",
                    """
                    CREATE TABLE skins (
                        owner         TEXT PRIMARY KEY,
                        texture_hash  TEXT NOT NULL,
                        slim          INTEGER NOT NULL,
                        pixels        BLOB NOT NULL,
                        updated_at    INTEGER NOT NULL
                    )"""
            }
    );

    private Migrations() {
    }

    static int latest() {
        return STEPS.size();
    }

    static void migrate(Connection c, Logger logger) throws SQLException {
        int current;
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            current = rs.next() ? rs.getInt(1) : 0;
        }
        if (current > STEPS.size()) {
            throw new SQLException("Database schema v" + current + " is newer than this plugin (v"
                    + STEPS.size() + "). Update the plugin.");
        }
        for (int v = current; v < STEPS.size(); v++) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                for (String sql : STEPS.get(v)) {
                    st.execute(sql);
                }
                st.execute("PRAGMA user_version = " + (v + 1));
                c.commit();
                logger.info("Database migrated to schema v" + (v + 1));
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }
}
