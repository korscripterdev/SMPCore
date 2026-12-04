package team.korscripterdev.smpcore.interactive;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingActionsTest {

    private final AtomicLong now = new AtomicLong(1_000);
    private final PendingActions pending = new PendingActions(now::get);
    private final UUID player = UUID.randomUUID();

    @Test
    void runsOnlyOnceEvenWhenClickedTwice() {
        AtomicInteger runs = new AtomicInteger();
        long token = pending.put(player, 5_000, runs::incrementAndGet);
        pending.consume(player, token).ifPresent(Runnable::run);
        pending.consume(player, token).ifPresent(Runnable::run);
        pending.consumeLatest(player).ifPresent(Runnable::run);
        assertEquals(1, runs.get());
    }

    @Test
    void expiredActionsNeverRun() {
        long token = pending.put(player, 5_000, () -> { });
        now.addAndGet(5_000);
        assertTrue(pending.consume(player, token).isEmpty());
    }

    @Test
    void anOldButtonCannotRunANewerAction() {
        AtomicInteger first = new AtomicInteger();
        AtomicInteger second = new AtomicInteger();
        long old = pending.put(player, 5_000, first::incrementAndGet);
        long current = pending.put(player, 5_000, second::incrementAndGet);
        assertTrue(pending.consume(player, old).isEmpty());
        pending.consume(player, current).ifPresent(Runnable::run);
        assertEquals(0, first.get());
        assertEquals(1, second.get());
    }

    @Test
    void cancelDropsTheAction() {
        long token = pending.put(player, 5_000, () -> { });
        assertTrue(pending.cancel(player));
        assertFalse(pending.cancel(player));
        assertTrue(pending.consume(player, token).isEmpty());
    }

    @Test
    void playersDoNotShareActions() {
        long token = pending.put(player, 5_000, () -> { });
        assertTrue(pending.consume(UUID.randomUUID(), token).isEmpty());
        assertTrue(pending.consume(player, token).isPresent());
    }
}
