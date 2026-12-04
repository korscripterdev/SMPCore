package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.component.PlayerHeads;
import team.korscripterdev.smpcore.core.SMPCore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chat state shared by the listener and the commands. Everything here is safe to read from the async chat thread.
 */
final class ChatService {

    static final String P = "smpcore.chat.";

    /** Position copied on the main thread so range checks never touch the world from the chat thread. */
    record Position(UUID world, double x, double y, double z) {

        static Position of(Location location) {
            return new Position(location.getWorld().getUID(), location.getX(), location.getY(), location.getZ());
        }

        boolean within(Position other, int range, boolean sameWorld) {
            if (!world.equals(other.world)) {
                return !sameWorld && range == 0;
            }
            if (range == 0) {
                return true;
            }
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return dx * dx + dy * dy + dz * dz <= (double) range * range;
        }
    }

    static final class Profile {
        final UUID uuid;
        volatile String active;
        /** Channel for the next message only, set by /channel <channel> <message>. */
        volatile String nextChannel;
        volatile boolean spy;
        volatile boolean mentions = true;
        volatile boolean privateMessages = true;
        final Map<String, Boolean> membership = new ConcurrentHashMap<>();
        final Set<UUID> ignored = ConcurrentHashMap.newKeySet();
        volatile UUID replyTo;
        volatile long lastMessageAt;
        volatile String lastMessage = "";
        volatile Component head = Component.empty();
        volatile Position position;

        Profile(UUID uuid) {
            this.uuid = uuid;
        }
    }

    private final SMPCore core;
    private final ChatModule module;
    private final Map<UUID, Profile> profiles = new ConcurrentHashMap<>();
    private final Map<String, ChatChannel> custom = new ConcurrentHashMap<>();
    private final Map<UUID, ChatStore.Mute> mutes = new ConcurrentHashMap<>();
    private volatile boolean locked;

    ChatService(SMPCore core, ChatModule module) {
        this.core = core;
        this.module = module;
    }

    // channels

    ChatChannel channel(String id) {
        if (id == null) {
            return null;
        }
        String key = id.toLowerCase(java.util.Locale.ROOT);
        ChatChannel configured = module.settings().channels().get(key);
        return configured != null ? configured : custom.get(key);
    }

    List<ChatChannel> channels() {
        List<ChatChannel> all = new ArrayList<>(module.settings().channels().values());
        all.addAll(custom.values());
        all.sort((a, b) -> a.custom() != b.custom() ? Boolean.compare(a.custom(), b.custom()) : a.id().compareTo(b.id()));
        return all;
    }

    void loadCustom() {
        module.store().customChannels(module.settings().format()).thenAccept(list -> {
            custom.clear();
            for (ChatChannel channel : list) {
                if (!module.settings().channels().containsKey(channel.key())) {
                    custom.put(channel.key(), channel);
                }
            }
        });
    }

    void putCustom(ChatChannel channel) {
        custom.put(channel.key(), channel);
        module.store().saveChannel(channel);
    }

    void removeCustom(ChatChannel channel) {
        custom.remove(channel.key());
        module.store().deleteChannel(channel.key());
        for (Profile profile : profiles.values()) {
            profile.membership.remove(channel.key());
            if (channel.key().equals(profile.active)) {
                profile.active = null;
            }
        }
    }

    long ownedBy(UUID owner) {
        return custom.values().stream().filter(c -> owner.equals(c.owner())).count();
    }

    boolean canUse(Player player, ChatChannel channel) {
        return channel.permission().isEmpty() || core.permissions().has(player, channel.permission());
    }

    boolean hears(Player player, ChatChannel channel) {
        if (!canUse(player, channel)) {
            return false;
        }
        Profile profile = profile(player.getUniqueId());
        if (channel.custom()) {
            return profile.membership.getOrDefault(channel.key(), false);
        }
        return !channel.leavable() || profile.membership.getOrDefault(channel.key(), channel.autoJoin());
    }

    /** The channel plain chat goes to; falls back to the default channel when the chosen one is gone or forbidden. */
    ChatChannel active(Player player) {
        return resolve(player, profile(player.getUniqueId()).active);
    }

    /** The channel for the message being sent now: a one-message override if set, otherwise the focused channel. */
    ChatChannel forMessage(Player player) {
        Profile profile = profile(player.getUniqueId());
        String override = profile.nextChannel;
        profile.nextChannel = null;
        return resolve(player, override != null ? override : profile.active);
    }

    private ChatChannel resolve(Player player, String id) {
        ChatChannel chosen = channel(id);
        if (chosen != null && canUse(player, chosen)) {
            return chosen;
        }
        return module.settings().channels().get(module.settings().defaultChannel());
    }

    int listeners(ChatChannel channel) {
        int count = 0;
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (hears(player, channel)) {
                count++;
            }
        }
        return count;
    }

    // profiles

    Profile profile(UUID uuid) {
        return profiles.computeIfAbsent(uuid, Profile::new);
    }

    Collection<Profile> profiles() {
        return profiles.values();
    }

    /** Called on the main thread when a player joins or the module enables. */
    void load(Player player) {
        Profile profile = profile(player.getUniqueId());
        refresh(player, profile);
        module.store().state(player.getUniqueId()).thenAccept(state -> {
            profile.active = state.active();
            profile.spy = state.spy();
            profile.mentions = state.mentions();
            profile.privateMessages = state.privateMessages();
            profile.membership.putAll(state.membership());
            profile.ignored.addAll(state.ignored());
        });
    }

    void refresh(Player player, Profile profile) {
        profile.position = Position.of(player.getLocation());
        profile.head = module.settings().showHeads() ? PlayerHeads.of(player) : Component.empty();
    }

    void unload(UUID uuid) {
        profiles.remove(uuid);
    }

    void save(Profile profile) {
        module.store().saveState(profile.uuid, profile.active, profile.spy, profile.mentions, profile.privateMessages);
    }

    /** Main thread: copy positions for range checks. */
    void snapshotPositions() {
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            Profile profile = profiles.get(player.getUniqueId());
            if (profile != null) {
                profile.position = Position.of(player.getLocation());
            }
        }
    }

    // mutes and lock

    void loadMutes() {
        module.store().mutes().thenAccept(loaded -> {
            mutes.clear();
            mutes.putAll(loaded);
        });
    }

    Optional<ChatStore.Mute> mute(UUID uuid) {
        ChatStore.Mute mute = mutes.get(uuid);
        if (mute == null) {
            return Optional.empty();
        }
        if (!mute.active()) {
            mutes.remove(uuid);
            module.store().deleteMute(uuid);
            return Optional.empty();
        }
        return Optional.of(mute);
    }

    Collection<ChatStore.Mute> mutes() {
        return mutes.values().stream().filter(ChatStore.Mute::active).toList();
    }

    void mute(ChatStore.Mute mute) {
        mutes.put(mute.uuid(), mute);
        module.store().saveMute(mute);
    }

    boolean unmute(UUID uuid) {
        boolean removed = mutes.remove(uuid) != null;
        module.store().deleteMute(uuid);
        return removed;
    }

    boolean locked() {
        return locked;
    }

    void locked(boolean value) {
        locked = value;
    }
}
