package team.korscripterdev.smpcore.feature.killlog;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KillLogTest {

    @TempDir
    Path directory;
    Database database;
    KillStore store;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();

    @BeforeEach
    void open() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(directory.resolve("test.db"));
        database.migrate("killlog", KillStore.MIGRATIONS);
        store = new KillStore(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    private KillStore.Entry kill(UUID killer, UUID victim, boolean counted) {
        return new KillStore.Entry(killer, victim, "DIAMOND_SWORD", "world", 1, 2, 3, System.currentTimeMillis(), counted);
    }

    @Test
    void repeatKillsAreLoggedButNotCounted() {
        store.kill(kill(a, b, true), 1).join();
        store.death(b).join();
        store.kill(kill(a, b, false), 1).join();
        store.death(b).join();
        assertEquals(new KillStore.Stats(1, 0, 1), store.stats(a).join());
        assertEquals(new KillStore.Stats(0, 2, 0), store.stats(b).join());
        assertEquals(2, store.recent(a, 10).join().size());
        assertFalse(store.recent(a, 10).join().getFirst().counted());
    }

    @Test
    void bestStreakKeepsTheMaximum() {
        store.kill(kill(a, b, true), 3).join();
        store.kill(kill(a, b, true), 1).join();
        assertEquals(3, store.stats(a).join().bestStreak());
        assertEquals(2, store.stats(a).join().kills());
        assertEquals(1, store.top(10).join().size());
        assertEquals(2.0, new KillStore.Stats(2, 0, 0).ratio());
        assertEquals(0.5, new KillStore.Stats(1, 2, 0).ratio());
    }

    @Test
    void everyDamageCauseHasAMessage() {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(resources.resolve("languages/en_us/killlog.yml").toFile());
        for (EntityDamageEvent.DamageCause cause : EntityDamageEvent.DamageCause.values()) {
            String key = KillLogModule.causeKey(cause.name());
            assertTrue(messages.isString("killlog.cause." + key), cause + " -> " + key);
        }
        assertEquals("fire-tick", KillLogModule.causeKey("FIRE_TICK"));
        assertEquals("generic", KillLogModule.causeKey("SOMETHING_NEW"));
        for (String cause : KillLogModule.CAUSES) {
            assertTrue(messages.isString("killlog.cause." + cause), cause);
        }
    }
}
