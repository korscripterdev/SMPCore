package team.korscripterdev.smpcore.placeholder;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Database values for placeholders, which must answer right away. {@link #get} returns the last value read and
 * starts a new read in the background once it is older than the refresh time, so a placeholder shows a value a
 * few seconds old at worst and the database is asked at most once per key and refresh time.
 */
public final class AsyncValues<K, V> {

    private static final class Slot<V> {
        final V value;
        final long loadedAt;
        final boolean loading;

        Slot(V value, long loadedAt, boolean loading) {
            this.value = value;
            this.loadedAt = loadedAt;
            this.loading = loading;
        }
    }

    private final ConcurrentMap<K, Slot<V>> slots = new ConcurrentHashMap<>();
    private final Function<K, CompletableFuture<V>> loader;
    private final LongSupplier refreshMillis;
    private final LongSupplier clock;
    private final int maxSize;

    public AsyncValues(Function<K, CompletableFuture<V>> loader, LongSupplier refreshMillis) {
        this(loader, refreshMillis, System::currentTimeMillis, 10_000);
    }

    AsyncValues(Function<K, CompletableFuture<V>> loader, LongSupplier refreshMillis, LongSupplier clock, int maxSize) {
        this.loader = loader;
        this.refreshMillis = refreshMillis;
        this.clock = clock;
        this.maxSize = maxSize;
    }

    /** The last value read for {@code key}, or null before the first read finished. */
    public V get(K key) {
        long now = clock.getAsLong();
        Slot<V> slot = slots.get(key);
        if (slot == null || !slot.loading && now - slot.loadedAt >= refreshMillis.getAsLong()) {
            start(key, slot, now);
        }
        return slot == null ? null : slot.value;
    }

    /** Forgets a value so the next {@link #get} reads it again, for example after a change the module knows of. */
    public void invalidate(K key) {
        slots.remove(key);
    }

    public void clear() {
        slots.clear();
    }

    int size() {
        return slots.size();
    }

    private void start(K key, Slot<V> previous, long now) {
        Slot<V> marker = new Slot<>(previous == null ? null : previous.value, previous == null ? 0 : previous.loadedAt, true);
        boolean claimed = previous == null ? slots.putIfAbsent(key, marker) == null : slots.replace(key, previous, marker);
        if (!claimed) {
            return; // another thread started the read
        }
        if (slots.size() > maxSize) {
            prune(now);
        }
        CompletableFuture<V> future;
        try {
            future = loader.apply(key);
        } catch (RuntimeException e) {
            future = CompletableFuture.failedFuture(e);
        }
        future.whenComplete((value, error) -> {
            long done = clock.getAsLong();
            // a failed read keeps the old value and is tried again after the refresh time
            Slot<V> next = error == null ? new Slot<>(value, done, false) : new Slot<>(marker.value, done, false);
            slots.replace(key, marker, next);
        });
    }

    /** Drops values nobody asked for in a while, so players who left do not stay in memory. */
    private void prune(long now) {
        long stale = Math.max(60_000, refreshMillis.getAsLong() * 12);
        slots.entrySet().removeIf(e -> !e.getValue().loading && now - e.getValue().loadedAt > stale);
        if (slots.size() > maxSize) {
            slots.entrySet().removeIf(e -> !e.getValue().loading);
        }
    }
}
