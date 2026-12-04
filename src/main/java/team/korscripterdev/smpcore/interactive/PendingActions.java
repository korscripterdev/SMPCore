package team.korscripterdev.smpcore.interactive;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Actions waiting for one player's confirmation. Each player has at most one; a newer one replaces it. An action
 * runs at most once: {@link #consume} removes it atomically, so a double click or a click plus a typed confirm
 * cannot run it twice, and an expired or replaced token never runs.
 */
public final class PendingActions {

    public record Pending(long token, long expiresAt, Runnable action) {
    }

    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final AtomicLong tokens = new AtomicLong();
    private final LongSupplier clock;

    public PendingActions(LongSupplier clock) {
        this.clock = clock;
    }

    public long put(UUID player, long lifetimeMillis, Runnable action) {
        long token = tokens.incrementAndGet();
        pending.put(player, new Pending(token, clock.getAsLong() + lifetimeMillis, action));
        return token;
    }

    /** Removes and returns the action if {@code token} is still the player's current, unexpired one. */
    public Optional<Runnable> consume(UUID player, long token) {
        Pending current = pending.get(player);
        if (current == null || current.token() != token || !pending.remove(player, current)) {
            return Optional.empty();
        }
        return current.expiresAt() > clock.getAsLong() ? Optional.of(current.action()) : Optional.empty();
    }

    /** Removes and returns the player's current action, whatever its token, if it has not expired. */
    public Optional<Runnable> consumeLatest(UUID player) {
        Pending current = pending.remove(player);
        return current != null && current.expiresAt() > clock.getAsLong() ? Optional.of(current.action()) : Optional.empty();
    }

    public boolean cancel(UUID player) {
        return pending.remove(player) != null;
    }

    public void clear() {
        pending.clear();
    }
}
