package team.korscripterdev.smpcore.feature.friends;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Friendships are stored once per direction so each player's list is a single indexed lookup.
 */
final class FriendStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE friends (owner TEXT NOT NULL, friend TEXT NOT NULL, since INTEGER NOT NULL, favourite INTEGER NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (owner, friend))",
            "CREATE TABLE friend_requests (sender TEXT NOT NULL, target TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY (sender, target))",
            "CREATE INDEX friend_requests_target ON friend_requests(target)",
            "CREATE TABLE friend_settings (uuid TEXT PRIMARY KEY, accepting INTEGER NOT NULL DEFAULT 1, notify INTEGER NOT NULL DEFAULT 1)"));

    record Friendship(UUID friend, long since, boolean favourite) {
    }

    record Settings(boolean accepting, boolean notices) {
        static final Settings DEFAULT = new Settings(true, true);
    }

    /** Everything one player needs while online. */
    record Data(Map<UUID, Friendship> friends, Map<UUID, Long> incoming, Map<UUID, Long> outgoing, Settings settings) {
    }

    enum AddResult { REQUESTED, ACCEPTED, ALREADY_FRIENDS, ALREADY_REQUESTED }

    private final Database database;

    FriendStore(Database database) {
        this.database = database;
    }

    CompletableFuture<Data> load(UUID uuid) {
        return database.query(c -> {
            Map<UUID, Friendship> friends = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT friend, since, favourite FROM friends WHERE owner = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        UUID friend = UUID.fromString(rs.getString(1));
                        friends.put(friend, new Friendship(friend, rs.getLong(2), rs.getInt(3) != 0));
                    }
                }
            }
            Map<UUID, Long> incoming = requests(c, "SELECT sender, created FROM friend_requests WHERE target = ?", uuid);
            Map<UUID, Long> outgoing = requests(c, "SELECT target, created FROM friend_requests WHERE sender = ?", uuid);
            Settings settings = Settings.DEFAULT;
            try (PreparedStatement s = c.prepareStatement("SELECT accepting, notify FROM friend_settings WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next()) {
                        settings = new Settings(rs.getInt(1) != 0, rs.getInt(2) != 0);
                    }
                }
            }
            return new Data(friends, incoming, outgoing, settings);
        });
    }

    private static Map<UUID, Long> requests(Connection c, String sql, UUID uuid) throws SQLException {
        Map<UUID, Long> map = new HashMap<>();
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, uuid.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    map.put(UUID.fromString(rs.getString(1)), rs.getLong(2));
                }
            }
        }
        return map;
    }

    /**
     * Sends a request, or makes both players friends at once when the other player already asked. Runs in one
     * transaction so two players adding each other at the same moment end up as friends exactly once.
     */
    CompletableFuture<AddResult> request(UUID sender, UUID target, long now) {
        return database.transaction(c -> {
            if (exists(c, "SELECT 1 FROM friends WHERE owner = ? AND friend = ?", sender, target)) {
                return AddResult.ALREADY_FRIENDS;
            }
            if (exists(c, "SELECT 1 FROM friend_requests WHERE sender = ? AND target = ?", target, sender)) {
                befriend(c, sender, target, now);
                return AddResult.ACCEPTED;
            }
            if (exists(c, "SELECT 1 FROM friend_requests WHERE sender = ? AND target = ?", sender, target)) {
                return AddResult.ALREADY_REQUESTED;
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO friend_requests(sender, target, created) VALUES(?, ?, ?)")) {
                s.setString(1, sender.toString());
                s.setString(2, target.toString());
                s.setLong(3, now);
                s.executeUpdate();
            }
            return AddResult.REQUESTED;
        });
    }

    /** Accepts the request {@code sender} sent to {@code target}; false when there was none. */
    CompletableFuture<Boolean> accept(UUID target, UUID sender, long now) {
        return database.transaction(c -> {
            if (!exists(c, "SELECT 1 FROM friend_requests WHERE sender = ? AND target = ?", sender, target)) {
                return false;
            }
            befriend(c, sender, target, now);
            return true;
        });
    }

    private static void befriend(Connection c, UUID a, UUID b, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM friend_requests WHERE (sender = ? AND target = ?) OR (sender = ? AND target = ?)")) {
            s.setString(1, a.toString());
            s.setString(2, b.toString());
            s.setString(3, b.toString());
            s.setString(4, a.toString());
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO friends(owner, friend, since) VALUES(?, ?, ?)")) {
            for (UUID[] pair : new UUID[][]{{a, b}, {b, a}}) {
                s.setString(1, pair[0].toString());
                s.setString(2, pair[1].toString());
                s.setLong(3, now);
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    /** Removes a request in either direction; returns whether one existed. */
    CompletableFuture<Boolean> deleteRequest(UUID sender, UUID target) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM friend_requests WHERE sender = ? AND target = ?")) {
                s.setString(1, sender.toString());
                s.setString(2, target.toString());
                return s.executeUpdate() > 0;
            }
        });
    }

    CompletableFuture<Boolean> remove(UUID a, UUID b) {
        return database.transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM friends WHERE (owner = ? AND friend = ?) OR (owner = ? AND friend = ?)")) {
                s.setString(1, a.toString());
                s.setString(2, b.toString());
                s.setString(3, b.toString());
                s.setString(4, a.toString());
                return s.executeUpdate() > 0;
            }
        });
    }

    CompletableFuture<Void> favourite(UUID owner, UUID friend, boolean value) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE friends SET favourite = ? WHERE owner = ? AND friend = ?")) {
                s.setInt(1, value ? 1 : 0);
                s.setString(2, owner.toString());
                s.setString(3, friend.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> saveSettings(UUID uuid, Settings settings) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO friend_settings(uuid, accepting, notify) VALUES(?, ?, ?)")) {
                s.setString(1, uuid.toString());
                s.setInt(2, settings.accepting() ? 1 : 0);
                s.setInt(3, settings.notices() ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Integer> count(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM friends WHERE owner = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    private static boolean exists(Connection c, String sql, UUID a, UUID b) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, a.toString());
            s.setString(2, b.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }
}
