package team.korscripterdev.smpcore.feature.mail;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailTest {

    @TempDir
    Path directory;
    Database database;
    MailStore store;
    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();

    @BeforeEach
    void open() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(directory.resolve("test.db"));
        database.migrate("mail", MailStore.MIGRATIONS);
        store = new MailStore(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    @Test
    void mailWithItemsIsNeverDeleted() {
        long text = store.send(alice, "Alice", bob, "hi", null, 0).join();
        long items = store.send(alice, "Alice", bob, "", new byte[]{1, 2, 3}, 2).join();
        assertArrayEquals(new int[]{2, 2, 1}, store.counts(bob).join());
        assertFalse(store.delete(items).join());
        store.markRead(text).join();
        store.markRead(items).join();
        assertEquals(1, store.clearRead(bob).join());
        List<MailStore.Mail> inbox = store.inbox(bob).join();
        assertEquals(1, inbox.size());
        assertTrue(inbox.getFirst().hasItems());
        assertArrayEquals(new byte[]{1, 2, 3}, inbox.getFirst().items());
    }

    @Test
    void partialClaimKeepsTheRest() {
        long id = store.send(alice, "Alice", bob, "", new byte[]{1, 2, 3}, 3).join();
        store.setItems(id, new byte[]{9}, 1).join();
        MailStore.Mail mail = store.inbox(bob).join().getFirst();
        assertEquals(1, mail.itemCount());
        assertArrayEquals(new byte[]{9}, mail.items());
        assertTrue(mail.read());
        store.setItems(id, null, 0).join();
        assertFalse(store.inbox(bob).join().getFirst().hasItems());
        assertTrue(store.delete(id).join());
    }

    @Test
    void wrapsLongMessages() {
        assertEquals(List.of("one two", "three"), MailModule.wrap("one two three", 8));
        assertEquals(List.of("abcd", "efgh", "ij"), MailModule.wrap("abcdefghij", 4));
    }
}
