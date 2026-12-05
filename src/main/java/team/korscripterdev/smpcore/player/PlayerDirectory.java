package team.korscripterdev.smpcore.player;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every player who has joined, kept in memory for offline name lookups and persisted in the players table.
 * Also stores the language a player picked, and session start times for playtime.
 */
public final class PlayerDirectory implements PlayerLookup, Listener {

    public static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE players (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, name_lower TEXT NOT NULL, "
                    + "first_join INTEGER NOT NULL, last_seen INTEGER NOT NULL, locale TEXT, playtime_seconds INTEGER NOT NULL DEFAULT 0)",
            "CREATE INDEX players_name ON players(name_lower)"),
            // what the pause-screen menu last saw of each player's permissions, see PauseMenus
            Migration.of(2, "ALTER TABLE players ADD COLUMN menu_permissions TEXT"));

    /** Join information other modules (welcome, mail) read during the same join event. */
    public record JoinInfo(boolean firstJoin, long previousLastSeen) {
    }

    private final Database database;
    private final Messages messages;
    private final Map<UUID, KnownPlayer> byId = new ConcurrentHashMap<>();
    private final Map<String, UUID> byName = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sessionStart = new ConcurrentHashMap<>();
    private final Map<UUID, Long> storedPlaytime = new ConcurrentHashMap<>();
    private final Map<UUID, JoinInfo> lastJoin = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Boolean>> menuPermissions = new ConcurrentHashMap<>();

    public PlayerDirectory(Database database, Messages messages) {
        this.database = database;
        this.messages = messages;
    }

    public void loadAll() {
        database.sync(c -> {
            try (PreparedStatement statement = c.prepareStatement(
                    "SELECT uuid, name, first_join, last_seen, locale, playtime_seconds, menu_permissions FROM players");
                 ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString(1));
                    KnownPlayer player = new KnownPlayer(uuid, rs.getString(2), rs.getLong(3), rs.getLong(4));
                    remember(player);
                    String locale = rs.getString(5);
                    if (locale != null && !locale.isEmpty()) {
                        messages.setChosenLocale(uuid, locale);
                    }
                    storedPlaytime.put(uuid, rs.getLong(6));
                    Map<String, Boolean> permissions = decodePermissions(rs.getString(7));
                    if (!permissions.isEmpty()) {
                        menuPermissions.put(uuid, permissions);
                    }
                }
            }
            return null;
        });
    }

    private void remember(KnownPlayer player) {
        KnownPlayer previous = byId.put(player.uuid(), player);
        if (previous != null && !previous.name().equalsIgnoreCase(player.name())) {
            byName.remove(previous.name().toLowerCase(Locale.ROOT), player.uuid());
        }
        byName.put(player.name().toLowerCase(Locale.ROOT), player.uuid());
    }

    @Override
    public Optional<KnownPlayer> byName(String name) {
        UUID uuid = byName.get(name.toLowerCase(Locale.ROOT));
        return uuid == null ? Optional.empty() : Optional.ofNullable(byId.get(uuid));
    }

    @Override
    public Optional<KnownPlayer> byId(UUID uuid) {
        return Optional.ofNullable(byId.get(uuid));
    }

    @Override
    public Collection<String> names() {
        return byId.values().stream().map(KnownPlayer::name).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public int count() {
        return byId.size();
    }

    public Optional<JoinInfo> joinInfo(UUID uuid) {
        return Optional.ofNullable(lastJoin.get(uuid));
    }

    /** Total playtime in seconds including the current session. */
    public long playtimeSeconds(UUID uuid) {
        long stored = storedPlaytime.getOrDefault(uuid, 0L);
        Long start = sessionStart.get(uuid);
        return start == null ? stored : stored + (System.currentTimeMillis() - start) / 1000;
    }

    public CompletableFuture<Void> setLocale(UUID uuid, String locale) {
        messages.setChosenLocale(uuid, locale);
        return database.query(c -> {
            try (PreparedStatement statement = c.prepareStatement("UPDATE players SET locale = ? WHERE uuid = ?")) {
                statement.setString(1, locale == null || locale.isEmpty() ? null : locale);
                statement.setString(2, uuid.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    /**
     * The permissions a player had the last time the pause-screen menu checked them. That menu is sent while the
     * player is still connecting, before their permissions can be asked, so it starts from these.
     */
    public Map<String, Boolean> menuPermissions(UUID uuid) {
        return menuPermissions.getOrDefault(uuid, Map.of());
    }

    /** Remembers and stores the permissions the pause-screen menu saw; nothing is written when they did not change. */
    public CompletableFuture<Void> setMenuPermissions(UUID uuid, Map<String, Boolean> permissions) {
        Map<String, Boolean> copy = Map.copyOf(permissions);
        if (copy.equals(menuPermissions.put(uuid, copy))) {
            return CompletableFuture.completedFuture(null);
        }
        String encoded = encodePermissions(copy);
        return database.query(c -> {
            try (PreparedStatement statement = c.prepareStatement("UPDATE players SET menu_permissions = ? WHERE uuid = ?")) {
                statement.setString(1, encoded);
                statement.setString(2, uuid.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    /** {@code node=1;other=0}, sorted so the same permissions always give the same text. */
    static String encodePermissions(Map<String, Boolean> permissions) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Boolean> entry : new TreeMap<>(permissions).entrySet()) {
            if (!out.isEmpty()) {
                out.append(';');
            }
            out.append(entry.getKey()).append('=').append(entry.getValue() ? '1' : '0');
        }
        return out.toString();
    }

    static Map<String, Boolean> decodePermissions(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        Map<String, Boolean> permissions = new HashMap<>();
        for (String part : text.split(";")) {
            int split = part.lastIndexOf('=');
            if (split > 0) {
                permissions.put(part.substring(0, split), part.substring(split + 1).equals("1"));
            }
        }
        return Map.copyOf(permissions);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        KnownPlayer previous = byId.get(player.getUniqueId());
        boolean first = previous == null;
        lastJoin.put(player.getUniqueId(), new JoinInfo(first, first ? 0 : previous.lastSeen()));
        KnownPlayer updated = new KnownPlayer(player.getUniqueId(), player.getName(), first ? now : previous.firstJoin(), now);
        remember(updated);
        sessionStart.put(player.getUniqueId(), now);
        database.query(c -> {
            try (PreparedStatement statement = c.prepareStatement(
                    "INSERT INTO players(uuid, name, name_lower, first_join, last_seen) VALUES(?, ?, ?, ?, ?) "
                            + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, name_lower = excluded.name_lower, last_seen = excluded.last_seen")) {
                statement.setString(1, updated.uuid().toString());
                statement.setString(2, updated.name());
                statement.setString(3, updated.name().toLowerCase(Locale.ROOT));
                statement.setLong(4, updated.firstJoin());
                statement.setLong(5, now);
                statement.executeUpdate();
            }
            return null;
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        saveSession(event.getPlayer().getUniqueId());
    }

    private void saveSession(UUID uuid) {
        Long start = sessionStart.remove(uuid);
        long now = System.currentTimeMillis();
        long added = start == null ? 0 : Math.max(0, (now - start) / 1000);
        long total = storedPlaytime.merge(uuid, added, Long::sum);
        KnownPlayer known = byId.get(uuid);
        if (known != null) {
            byId.put(uuid, new KnownPlayer(uuid, known.name(), known.firstJoin(), now));
        }
        database.query(c -> {
            try (PreparedStatement statement = c.prepareStatement(
                    "UPDATE players SET last_seen = ?, playtime_seconds = ? WHERE uuid = ?")) {
                statement.setLong(1, now);
                statement.setLong(2, total);
                statement.setString(3, uuid.toString());
                statement.executeUpdate();
            }
            return null;
        });
    }

    /** Persists sessions of players still online, used on shutdown. */
    public void saveOnline(Collection<? extends Player> online) {
        for (Player player : online) {
            saveSession(player.getUniqueId());
        }
    }
}
