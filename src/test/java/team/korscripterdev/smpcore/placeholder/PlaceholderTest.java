package team.korscripterdev.smpcore.placeholder;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceholderTest {

    private final Set<String> disabled = new HashSet<>();
    private final PlaceholderRegistry registry = new PlaceholderRegistry(id -> !disabled.contains(id), null,
            Logger.getAnonymousLogger());

    private Runnable add(String name, String argument, boolean needsPlayer, PlaceholderRegistry.Source source) {
        return registry.register(new PlaceholderRegistry.Entry(name, "test", "test." + name, argument, needsPlayer, source));
    }

    @Test
    void namesAndArgumentsAreMatched() {
        add("economy_balance", "currency", false, (p, a) -> "balance:" + a);
        add("economy_balance_raw", "currency", false, (p, a) -> "raw:" + a);
        add("economy_currency", "", false, (p, a) -> "coins");

        assertEquals("balance:", registry.resolve(null, "economy_balance"));
        assertEquals("balance:Gems", registry.resolve(null, "economy_balance_Gems"));
        // the longest name wins, so balance_raw is not read as balance with argument "raw"
        assertEquals("raw:", registry.resolve(null, "economy_balance_raw"));
        assertEquals("raw:gems", registry.resolve(null, "economy_balance_raw_gems"));
        assertEquals("coins", registry.resolve(null, "ECONOMY_CURRENCY"));
        // a placeholder without arguments does not swallow extra words
        assertNull(registry.resolve(null, "economy_currency_extra"));
        assertNull(registry.resolve(null, "unknown"));
        assertNull(registry.resolve(null, ""));
    }

    @Test
    void disabledFeaturesAndMissingPlayersGiveNothing() {
        add("combat_tagged", "", true, (p, a) -> "yes");
        add("chat_locked", "", false, (p, a) -> "no");
        assertNull(registry.resolve(null, "combat_tagged"));
        assertEquals("no", registry.resolve(null, "chat_locked"));
        disabled.add("test.chat_locked");
        assertNull(registry.resolve(null, "chat_locked"));
    }

    @Test
    void failingSourcesGiveAnEmptyValue() {
        add("broken", "", false, (p, a) -> {
            throw new IllegalStateException("boom");
        });
        add("nothing", "", false, (p, a) -> null);
        assertEquals("", registry.resolve(null, "broken"));
        assertEquals("", registry.resolve(null, "nothing"));
    }

    @Test
    void textIsFilledInAndUnknownOnesAreKept() {
        add("server_name", "", false, (p, a) -> "Smp $1 \\o/");
        String text = registry.apply(null, "Hi %smpcore_server_name% and %smpcore_nope% and %other_thing%");
        assertEquals("Hi Smp $1 \\o/ and %smpcore_nope% and %other_thing%", text);
    }

    @Test
    void registrationIsCheckedAndUndone() {
        Runnable remove = add("mail_unread", "", true, (p, a) -> "1");
        assertThrows(IllegalStateException.class, () -> add("mail_unread", "", true, (p, a) -> "2"));
        assertThrows(IllegalArgumentException.class, () -> add("Mail_Total", "", true, (p, a) -> "2"));
        remove.run();
        assertTrue(registry.find("mail_unread").isEmpty());
        add("mail_unread", "", true, (p, a) -> "3");
    }

    @Test
    void asyncValuesLoadOnceAndRefreshAfterTheirTime() {
        AtomicLong now = new AtomicLong(1_000);
        AtomicInteger loads = new AtomicInteger();
        AtomicReference<CompletableFuture<Integer>> pending = new AtomicReference<>();
        AsyncValues<String, Integer> values = new AsyncValues<>(key -> {
            loads.incrementAndGet();
            pending.set(new CompletableFuture<>());
            return pending.get();
        }, () -> 5_000, now::get, 100);

        assertNull(values.get("a"));
        assertNull(values.get("a"));
        assertEquals(1, loads.get(), "a read in progress is not started twice");
        pending.get().complete(7);
        assertEquals(7, values.get("a"));
        now.addAndGet(4_999);
        assertEquals(7, values.get("a"));
        assertEquals(1, loads.get());
        now.addAndGet(1);
        assertEquals(7, values.get("a"), "the old value is shown while it is read again");
        assertEquals(2, loads.get());
        pending.get().completeExceptionally(new RuntimeException("database down"));
        assertEquals(7, values.get("a"), "a failed read keeps the old value");
        now.addAndGet(5_000);
        values.get("a");
        assertEquals(3, loads.get());
        pending.get().complete(9);
        assertEquals(9, values.get("a"));
        values.invalidate("a");
        assertNull(values.get("a"));
    }

    @Test
    void asyncValuesDropOldEntries() {
        AtomicLong now = new AtomicLong(0);
        AsyncValues<Integer, Integer> values = new AsyncValues<>(CompletableFuture::completedFuture, () -> 1_000, now::get, 10);
        for (int i = 0; i < 10; i++) {
            values.get(i);
        }
        now.addAndGet(120_000);
        values.get(100);
        assertTrue(values.size() <= 2, "entries not asked for in a long time are dropped, size " + values.size());
    }

    @Test
    void numbersHaveShortAndPlainForms() {
        assertEquals("1234.5", PlaceholderNumbers.plain(123_450, 2));
        assertEquals("0", PlaceholderNumbers.plain(0, 2));
        assertEquals("12", PlaceholderNumbers.plain(12, 0));
        assertEquals("999.99", PlaceholderNumbers.compact(99_999, 2));
        assertEquals("1.2k", PlaceholderNumbers.compact(129_999, 2));
        assertEquals("1k", PlaceholderNumbers.compact(1_000, 0));
        assertEquals("3.4M", PlaceholderNumbers.compact(3_499_999, 0));
        assertEquals("-2.5B", PlaceholderNumbers.compact(-2_500_000_000L, 0));
        assertEquals("9223.3Q", PlaceholderNumbers.compact(Long.MAX_VALUE, 0));
        assertEquals("1.50", PlaceholderNumbers.ratio(3, 2));
        assertEquals("4.00", PlaceholderNumbers.ratio(4, 0));
        assertEquals("0.33", PlaceholderNumbers.ratio(1, 3));
    }
}
