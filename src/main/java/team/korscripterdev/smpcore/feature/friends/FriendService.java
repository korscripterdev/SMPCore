package team.korscripterdev.smpcore.feature.friends;

import team.korscripterdev.smpcore.api.social.Friends;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Friend lists of online players, kept in memory so the {@link Friends} API answers on the main thread.
 */
final class FriendService implements Friends {

    static final class Profile {
        final Map<UUID, FriendStore.Friendship> friends = new ConcurrentHashMap<>();
        final Map<UUID, Long> incoming = new ConcurrentHashMap<>();
        final Map<UUID, Long> outgoing = new ConcurrentHashMap<>();
        volatile FriendStore.Settings settings = FriendStore.Settings.DEFAULT;
        volatile boolean loaded;
    }

    private final Map<UUID, Profile> profiles = new ConcurrentHashMap<>();
    private volatile FriendStore store;

    void store(FriendStore store) {
        this.store = store;
    }

    FriendStore store() {
        return store;
    }

    CompletableFuture<Profile> load(UUID uuid) {
        return store.load(uuid).thenApply(data -> {
            Profile profile = profiles.computeIfAbsent(uuid, id -> new Profile());
            profile.friends.clear();
            profile.friends.putAll(data.friends());
            profile.incoming.clear();
            profile.incoming.putAll(data.incoming());
            profile.outgoing.clear();
            profile.outgoing.putAll(data.outgoing());
            profile.settings = data.settings();
            profile.loaded = true;
            return profile;
        });
    }

    /** Cached profile of an online player, or a fresh load for anyone else. */
    CompletableFuture<Profile> get(UUID uuid) {
        Profile cached = profiles.get(uuid);
        return cached != null && cached.loaded ? CompletableFuture.completedFuture(cached) : load(uuid).thenApply(profile -> {
            if (org.bukkit.Bukkit.getPlayer(uuid) == null) {
                profiles.remove(uuid);
            }
            return profile;
        });
    }

    Profile cached(UUID uuid) {
        return profiles.get(uuid);
    }

    void unload(UUID uuid) {
        profiles.remove(uuid);
    }

    /** Applies a change to the cached profile of a player if they are loaded. */
    void ifCached(UUID uuid, java.util.function.Consumer<Profile> change) {
        Profile profile = profiles.get(uuid);
        if (profile != null) {
            change.accept(profile);
        }
    }

    @Override
    public boolean areFriends(UUID a, UUID b) {
        Profile pa = profiles.get(a);
        if (pa != null && pa.loaded) {
            return pa.friends.containsKey(b);
        }
        Profile pb = profiles.get(b);
        return pb != null && pb.friends.containsKey(a);
    }

    @Override
    public Set<UUID> friendsOf(UUID player) {
        Profile profile = profiles.get(player);
        return profile == null ? Set.of() : Set.copyOf(profile.friends.keySet());
    }
}
