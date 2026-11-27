package net.kebabrepublic.passport.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns the SQLite connection. Every query runs on one dedicated thread, which serialises writes
 * (so two clerks acting at once cannot race) and keeps all I/O off the server thread.
 */
public final class Database implements AutoCloseable {

    @FunctionalInterface
    public interface Work<T> {
        T run(Connection c) throws Exception;
    }

    private final Logger logger;
    private final ExecutorService executor;
    private Connection connection;

    private Database(Logger logger) {
        this.logger = logger;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "KebabPassport-DB");
            t.setDaemon(true);
            return t;
        });
    }

    /** Opens (and migrates) the database at {@code file}; use ":memory:" in tests. */
    public static Database open(Path file, Logger logger) throws Exception {
        Database db = new Database(logger);
        String url = file == null ? "jdbc:sqlite::memory:" : "jdbc:sqlite:" + file.toAbsolutePath();
        db.submit(c -> null); // warm the thread
        db.executor.submit(() -> {
            Class.forName("org.sqlite.JDBC");
            db.connection = DriverManager.getConnection(url);
            try (Statement st = db.connection.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
                if (file != null) {
                    st.execute("PRAGMA journal_mode = WAL");
                    st.execute("PRAGMA synchronous = NORMAL");
                }
            }
            Migrations.migrate(db.connection, logger);
            return null;
        }).get(30, TimeUnit.SECONDS);
        return db;
    }

    /** Runs {@code work} on the database thread. */
    public <T> CompletableFuture<T> submit(Work<T> work) {
        CompletableFuture<T> f = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    f.complete(work.run(connection));
                } catch (Throwable t) {
                    f.completeExceptionally(t);
                }
            });
        } catch (Exception rejected) {
            f.completeExceptionally(rejected);
        }
        return f;
    }

    /** Runs {@code work} inside a transaction on the database thread. */
    public <T> CompletableFuture<T> transaction(Work<T> work) {
        return submit(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (Throwable t) {
                try {
                    c.rollback();
                } catch (SQLException e) {
                    logger.log(Level.WARNING, "Rollback failed", e);
                }
                throw t;
            } finally {
                c.setAutoCommit(auto);
            }
        });
    }

    /** Finishes queued work (bounded wait) and closes the connection. */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.warning("Database queue did not drain in time; forcing shutdown");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Closing database failed", e);
        }
    }
}
