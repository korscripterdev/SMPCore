package team.korscripterdev.smpcore.feature.friends;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FriendStoreTest {

    @TempDir
    Path directory;
    Database database;
    FriendStore store;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();

    @BeforeEach
    void open() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(directory.resolve("test.db"));
        database.migrate("friends", FriendStore.MIGRATIONS);
        store = new FriendStore(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    @Test
    void requestThenAccept() {
        assertEquals(FriendStore.AddResult.REQUESTED, store.request(a, b, 1).join());
        assertEquals(FriendStore.AddResult.ALREADY_REQUESTED, store.request(a, b, 2).join());
        assertTrue(store.load(b).join().incoming().containsKey(a));
        assertTrue(store.load(a).join().outgoing().containsKey(b));
        assertFalse(store.accept(a, b, 3).join(), "the sender cannot accept their own request");
        assertTrue(store.accept(b, a, 3).join());
        assertTrue(store.load(a).join().friends().containsKey(b));
        assertTrue(store.load(b).join().friends().containsKey(a));
        assertTrue(store.load(b).join().incoming().isEmpty());
        assertEquals(FriendStore.AddResult.ALREADY_FRIENDS, store.request(b, a, 4).join());
    }

    @Test
    void askingBackAcceptsAtOnce() {
        store.request(a, b, 1).join();
        assertEquals(FriendStore.AddResult.ACCEPTED, store.request(b, a, 2).join());
        assertEquals(1, store.count(a).join());
        assertEquals(1, store.count(b).join());
    }

    @Test
    void simultaneousRequestsEndAsOneFriendship() {
        for (int i = 0; i < 50; i++) {
            UUID x = UUID.randomUUID();
            UUID y = UUID.randomUUID();
            CompletableFuture<FriendStore.AddResult> first = store.request(x, y, 1);
            CompletableFuture<FriendStore.AddResult> second = store.request(y, x, 1);
            List<FriendStore.AddResult> results = List.of(first.join(), second.join());
            assertTrue(results.contains(FriendStore.AddResult.REQUESTED));
            assertTrue(results.contains(FriendStore.AddResult.ACCEPTED));
            assertEquals(1, store.count(x).join());
            assertEquals(1, store.count(y).join());
        }
    }

    @Test
    void denyAndRemove() {
        store.request(a, b, 1).join();
        assertTrue(store.deleteRequest(a, b).join());
        assertFalse(store.deleteRequest(a, b).join());
        store.request(a, b, 1).join();
        store.accept(b, a, 2).join();
        store.favourite(a, b, true).join();
        assertTrue(store.load(a).join().friends().get(b).favourite());
        assertFalse(store.load(b).join().friends().get(a).favourite());
        assertTrue(store.remove(b, a).join());
        assertEquals(0, store.count(a).join());
        assertEquals(0, store.count(b).join());
    }

    @Test
    void settingsPersist() {
        assertEquals(FriendStore.Settings.DEFAULT, store.load(a).join().settings());
        store.saveSettings(a, new FriendStore.Settings(false, true)).join();
        assertFalse(store.load(a).join().settings().accepting());
    }
}
