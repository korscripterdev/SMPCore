package team.korscripterdev.smpcore.player;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.localization.TranslationFilesTest;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerDirectoryTest {

    @TempDir
    Path directory;
    Database database;
    Messages messages;

    @BeforeEach
    void open() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(directory.resolve("test.db"));
        messages = new Messages(Logger.getLogger("test"), TranslationFilesTest.bundled(new ArrayList<>()));
    }

    @AfterEach
    void close() {
        database.close();
    }

    private void insert(UUID uuid, String name) {
        database.sync(c -> {
            try (PreparedStatement statement = c.prepareStatement(
                    "INSERT INTO players(uuid, name, name_lower, first_join, last_seen) VALUES(?, ?, ?, 0, 0)")) {
                statement.setString(1, uuid.toString());
                statement.setString(2, name);
                statement.setString(3, name.toLowerCase());
                statement.executeUpdate();
            }
            return null;
        });
    }

    /** A server that ran the first version keeps its players and gains the new column. */
    @Test
    void upgradesAnExistingTableAndKeepsMenuPermissions() {
        database.migrate("players", List.of(PlayerDirectory.MIGRATIONS.getFirst()));
        UUID uuid = UUID.randomUUID();
        insert(uuid, "Steve");
        database.migrate("players", PlayerDirectory.MIGRATIONS);

        PlayerDirectory players = new PlayerDirectory(database, messages);
        players.loadAll();
        assertTrue(players.byId(uuid).isPresent());
        assertTrue(players.menuPermissions(uuid).isEmpty());

        players.setMenuPermissions(uuid, Map.of("smpcore.home.use", true, "smpcore.admin.modules", false)).join();
        PlayerDirectory reloaded = new PlayerDirectory(database, messages);
        reloaded.loadAll();
        assertEquals(Map.of("smpcore.home.use", true, "smpcore.admin.modules", false), reloaded.menuPermissions(uuid));
    }

    @Test
    void permissionsSurviveTheirTextForm() {
        Map<String, Boolean> permissions = Map.of("smpcore.mail.use", true, "smpcore.economy.balance", false, "a.b", true);
        String text = PlayerDirectory.encodePermissions(permissions);
        assertEquals("a.b=1;smpcore.economy.balance=0;smpcore.mail.use=1", text);
        assertEquals(permissions, PlayerDirectory.decodePermissions(text));
        assertTrue(PlayerDirectory.decodePermissions(null).isEmpty());
        assertTrue(PlayerDirectory.decodePermissions("broken;=1").isEmpty());
    }
}
