package team.korscripterdev.smpcore.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite storage. Every statement runs on one dedicated thread, which serialises writes and
 * makes multi-statement operations such as money transfers atomic without row locking.
 */
public final class Database implements AutoCloseable {

    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "SMPCore-Database");
        thread.setDaemon(false);
        return thread;
    });
    private Connection connection;
    private volatile Thread databaseThread;

    public Database(Logger logger) {
        this.logger = logger;
    }

    public void open(Path file) throws SQLException {
        try {
            Files.createDirectories(file.getParent());
            Class.forName("org.sqlite.JDBC");
        } catch (Exception e) {
            throw new SQLException("SQLite driver is not available", e);
        }
        CompletableFuture<Void> opened = CompletableFuture.runAsync(() -> {
            databaseThread = Thread.currentThread();
            try {
                connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA journal_mode=WAL");
                    statement.execute("PRAGMA synchronous=NORMAL");
                    statement.execute("PRAGMA foreign_keys=ON");
                    statement.execute("PRAGMA busy_timeout=5000");
                    statement.execute("CREATE TABLE IF NOT EXISTS schema_versions (module TEXT PRIMARY KEY, version INTEGER NOT NULL)");
                }
            } catch (SQLException e) {
                throw new CompletionException(e);
            }
        }, executor);
        try {
            opened.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof SQLException sql) {
                throw sql;
            }
            throw e;
        }
    }

    public boolean isDatabaseThread() {
        return Thread.currentThread() == databaseThread;
    }

    public <T> CompletableFuture<T> query(SqlFunction<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.apply(connection);
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Database operation failed", e);
                throw new CompletionException(e);
            }
        }, executor);
    }

    /** Runs the work inside a transaction that is rolled back if it throws. */
    public <T> CompletableFuture<T> transaction(SqlFunction<T> work) {
        return query(c -> inTransaction(c, work));
    }

    /** Blocks the caller. Only for startup, shutdown and migrations. */
    public <T> T sync(SqlFunction<T> work) {
        return query(work).join();
    }

    static <T> T inTransaction(Connection connection, SqlFunction<T> work) throws SQLException {
        boolean previous = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T result = work.apply(connection);
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previous);
        }
    }

    public void migrate(String module, List<Migration> migrations) {
        if (migrations.isEmpty()) {
            return;
        }
        sync(c -> {
            int current = 0;
            try (PreparedStatement select = c.prepareStatement("SELECT version FROM schema_versions WHERE module = ?")) {
                select.setString(1, module);
                try (ResultSet rs = select.executeQuery()) {
                    if (rs.next()) {
                        current = rs.getInt(1);
                    }
                }
            }
            for (Migration migration : migrations.stream().sorted(Comparator.comparingInt(Migration::version)).toList()) {
                if (migration.version() <= current) {
                    continue;
                }
                inTransaction(c, conn -> {
                    try (Statement statement = conn.createStatement()) {
                        for (String sql : migration.statements()) {
                            statement.execute(sql);
                        }
                    }
                    try (PreparedStatement upsert = conn.prepareStatement(
                            "INSERT INTO schema_versions(module, version) VALUES(?, ?) "
                                    + "ON CONFLICT(module) DO UPDATE SET version = excluded.version")) {
                        upsert.setString(1, module);
                        upsert.setInt(2, migration.version());
                        upsert.executeUpdate();
                    }
                    return null;
                });
                logger.info("Applied " + module + " schema version " + migration.version());
            }
            return null;
        });
    }

    @Override
    public void close() {
        CompletableFuture<Void> closing = CompletableFuture.runAsync(() -> {
            try {
                if (connection != null) {
                    connection.close();
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Could not close database", e);
            }
        }, executor);
        executor.shutdown();
        try {
            closing.get(30, TimeUnit.SECONDS);
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.severe("Database writes did not finish within 30 seconds");
                executor.shutdownNow();
            }
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Database shutdown interrupted", e);
            executor.shutdownNow();
        }
    }
}
