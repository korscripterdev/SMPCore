package team.korscripterdev.smpcore.feature.teleport;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules chat buttons rely on: a request is identified by its id, and only a live request can be acted on. */
class TpaRequestTest {

    private final TeleportSettings settings = TeleportSettings.read(new SettingsReader(new YamlConfiguration(), "teleport.yml"));
    private final TpaService service = new TpaService(null, null, settings);
    private final UUID sender = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();

    @Test
    void everyRequestGetsItsOwnId() {
        TpaService.Request first = service.add(sender, target, false);
        TpaService.Request second = service.add(UUID.randomUUID(), target, false);
        assertNotEquals(first.id(), second.id());
    }

    @Test
    void anOldButtonCannotActOnANewerRequestFromTheSamePlayer() {
        TpaService.Request old = service.add(sender, target, false);
        TpaService.Request newer = service.add(sender, target, true);
        assertFalse(service.isPending(old));
        assertFalse(service.remove(old));
        assertTrue(service.isPending(newer));
    }

    @Test
    void aHandledRequestIsHandledOnce() {
        TpaService.Request request = service.add(sender, target, false);
        assertTrue(service.remove(request));
        assertFalse(service.remove(request));
        assertFalse(service.isPending(request));
    }

    @Test
    void expiredRequestsAreGoneBeforeTheSweep() {
        long longAgo = System.currentTimeMillis() - settings.requestTimeout().toMillis() - 1_000;
        TpaService.Request request = service.add(sender, target, false, longAgo);
        assertFalse(service.isPending(request));
        assertNull(service.find(sender, target));
        assertTrue(service.incoming(target).isEmpty());
        assertTrue(service.outgoing(sender).isEmpty());
    }

    @Test
    void concurrentClicksRemoveTheRequestOnlyOnce() throws Exception {
        TpaService.Request request = service.add(sender, target, false);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return service.remove(request);
            }));
        }
        start.countDown();
        int removed = 0;
        for (Future<Boolean> result : results) {
            removed += result.get(5, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdownNow();
        assertEquals(1, removed);
    }
}
