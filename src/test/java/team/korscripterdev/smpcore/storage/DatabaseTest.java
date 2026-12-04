package team.korscripterdev.smpcore.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DatabaseTest {

    @TempDir
    Path dir;
    Database database;

    @BeforeEach
    void open() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(dir.resolve("test.db"));
    }

    @AfterEach
    void close() {
        database.close();
    }

    private int count() {
        return database.sync(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM items"); ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        });
    }

    @Test
    void appliesMigrationsOnce() {
        List<Migration> migrations = List.of(Migration.of(1, "CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT)"),
                Migration.of(2, "ALTER TABLE items ADD COLUMN amount INTEGER NOT NULL DEFAULT 0"));
        database.migrate("test", migrations);
        database.migrate("test", migrations);
        database.sync(c -> c.createStatement().executeUpdate("INSERT INTO items(name, amount) VALUES('a', 1)"));
        assertEquals(1, count());
    }

    @Test
    void rollsBackFailedTransactions() {
        database.migrate("test", List.of(Migration.of(1, "CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")));
        assertThrows(CompletionException.class, () -> database.transaction(c -> {
            c.createStatement().executeUpdate("INSERT INTO items(name) VALUES('kept?')");
            throw new SQLException("simulated failure");
        }).join());
        assertEquals(0, count());
    }
}
