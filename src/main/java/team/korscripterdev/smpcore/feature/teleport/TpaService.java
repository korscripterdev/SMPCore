package team.korscripterdev.smpcore.feature.teleport;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import team.korscripterdev.smpcore.api.social.Friends;
import team.korscripterdev.smpcore.core.SMPCore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Pending teleport requests and each player's request preferences. Requests live in memory only and are
 * dropped when either player leaves; preferences and block lists are stored in the database.
 */
final class TpaService implements Listener {

    enum AutoAccept { OFF, FRIENDS, ALLOWED, ALL }

    /** A pending request. The id is unique for the server's uptime, so a button can only act on its own request. */
    record Request(long id, UUID sender, UUID target, boolean here, long created, long expires) {
    }

    static final class Profile {
        volatile TeleportStore.PlayerSettings settings;
        final Set<UUID> blocked = ConcurrentHashMap.newKeySet();
        final Set<UUID> allowed = ConcurrentHashMap.newKeySet();

        Profile(TeleportStore.PlayerSettings settings) {
            this.settings = settings;
        }
    }

    private final SMPCore core;
    private final TeleportStore store;
    private final Map<UUID, Map<UUID, Request>> incoming = new ConcurrentHashMap<>();
    private final Map<UUID, Profile> profiles = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong ids = new java.util.concurrent.atomic.AtomicLong();
    private volatile TeleportSettings settings;

    TpaService(SMPCore core, TeleportStore store, TeleportSettings settings) {
        this.core = core;
        this.store = store;
        this.settings = settings;
    }

    void settings(TeleportSettings settings) {
        this.settings = settings;
    }

    void loadOnline() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            load(player.getUniqueId());
        }
    }

    private void load(UUID uuid) {
        store.settings(uuid, settings.defaultAutoAccept()).thenCombine(store.list(uuid, "block"), (s, blocked) -> {
            Profile profile = new Profile(s);
            profile.blocked.addAll(blocked);
            profiles.put(uuid, profile);
            return profile;
        }).thenCombine(store.list(uuid, "allow"), (profile, allowed) -> {
            profile.allowed.addAll(allowed);
            return profile;
        });
    }

    Profile profile(UUID uuid) {
        return profiles.computeIfAbsent(uuid, k -> new Profile(TeleportStore.PlayerSettings.defaults(settings.defaultAutoAccept())));
    }

    void updateSettings(UUID uuid, java.util.function.UnaryOperator<TeleportStore.PlayerSettings> change) {
        Profile profile = profile(uuid);
        profile.settings = change.apply(profile.settings);
        store.saveSettings(uuid, profile.settings);
    }

    void resetSettings(UUID uuid) {
        Profile profile = profile(uuid);
        profile.settings = TeleportStore.PlayerSettings.defaults(settings.defaultAutoAccept());
        store.resetSettings(uuid);
    }

    boolean setListed(UUID owner, String kind, UUID other, boolean listed) {
        Set<UUID> set = kind.equals("block") ? profile(owner).blocked : profile(owner).allowed;
        boolean changed = listed ? set.add(other) : set.remove(other);
        if (changed) {
            store.setListed(owner, kind, other, listed);
        }
        return changed;
    }

    static AutoAccept parseAutoAccept(String raw) {
        try {
            return AutoAccept.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return AutoAccept.OFF;
        }
    }

    /** Whether the target wants this request accepted without asking. */
    boolean autoAccepts(UUID target, UUID sender) {
        Profile profile = profile(target);
        return switch (parseAutoAccept(profile.settings.autoAccept())) {
            case OFF -> false;
            case ALL -> true;
            case ALLOWED -> profile.allowed.contains(sender);
            case FRIENDS -> profile.allowed.contains(sender) || core.services().get(Friends.class)
                    .map(friends -> friends.areFriends(target, sender)).orElse(false);
        };
    }

    /** The live request from sender to target. Requests past their expiry count as gone even before the sweep. */
    Request find(UUID sender, UUID target) {
        Map<UUID, Request> map = incoming.get(target);
        Request request = map == null ? null : map.get(sender);
        return request != null && live(request) ? request : null;
    }

    private static boolean live(Request request) {
        return request.expires() > System.currentTimeMillis();
    }

    List<Request> incoming(UUID target) {
        Map<UUID, Request> map = incoming.get(target);
        if (map == null) {
            return List.of();
        }
        synchronized (map) {
            List<Request> list = new ArrayList<>(map.values());
            list.removeIf(request -> !live(request));
            java.util.Collections.reverse(list);
            return list;
        }
    }

    List<Request> outgoing(UUID sender) {
        List<Request> result = new ArrayList<>();
        for (Map<UUID, Request> map : incoming.values()) {
            synchronized (map) {
                Request request = map.get(sender);
                if (request != null && live(request)) {
                    result.add(request);
                }
            }
        }
        result.sort(java.util.Comparator.comparingLong(Request::created).reversed());
        return result;
    }

    Request add(UUID sender, UUID target, boolean here) {
        return add(sender, target, here, System.currentTimeMillis());
    }

    Request add(UUID sender, UUID target, boolean here, long now) {
        Request request = new Request(ids.incrementAndGet(), sender, target, here, now, now + settings.requestTimeout().toMillis());
        Map<UUID, Request> map = incoming.computeIfAbsent(target, k -> java.util.Collections.synchronizedMap(new LinkedHashMap<>()));
        synchronized (map) {
            map.remove(sender);
            map.put(sender, request);
        }
        return request;
    }

    /** Whether this exact request is still waiting: not accepted, denied, cancelled, expired or replaced. */
    boolean isPending(Request request) {
        Request current = find(request.sender(), request.target());
        return current != null && current.id() == request.id();
    }

    boolean remove(Request request) {
        Map<UUID, Request> map = incoming.get(request.target());
        if (map == null) {
            return false;
        }
        synchronized (map) {
            return map.remove(request.sender(), request);
        }
    }

    /** Removes expired requests and reports each one once. */
    void expire(Consumer<Request> onExpired) {
        long now = System.currentTimeMillis();
        for (Map<UUID, Request> map : incoming.values()) {
            List<Request> expired = new ArrayList<>();
            synchronized (map) {
                map.values().removeIf(request -> {
                    if (request.expires() <= now) {
                        expired.add(request);
                        return true;
                    }
                    return false;
                });
            }
            expired.forEach(onExpired);
        }
        incoming.values().removeIf(Map::isEmpty);
    }

    int pendingCount() {
        return incoming.values().stream().mapToInt(Map::size).sum();
    }

    Collection<UUID> profilesLoaded() {
        return profiles.keySet();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        incoming.remove(uuid);
        for (Map<UUID, Request> map : incoming.values()) {
            map.remove(uuid);
        }
        profiles.remove(uuid);
    }
}
