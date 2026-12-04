package team.korscripterdev.smpcore.feature.chat;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class ChatStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE chat_channels (id TEXT PRIMARY KEY, letter TEXT NOT NULL, color TEXT NOT NULL, owner TEXT, "
                    + "password_hash TEXT, range INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL)",
            "CREATE TABLE chat_members (uuid TEXT NOT NULL, channel TEXT NOT NULL, joined INTEGER NOT NULL, PRIMARY KEY (uuid, channel))",
            "CREATE TABLE chat_state (uuid TEXT PRIMARY KEY, active TEXT, spy INTEGER NOT NULL DEFAULT 0, "
                    + "mentions INTEGER NOT NULL DEFAULT 1, private_messages INTEGER NOT NULL DEFAULT 1)",
            "CREATE TABLE chat_ignores (owner TEXT NOT NULL, other TEXT NOT NULL, PRIMARY KEY (owner, other))",
            "CREATE TABLE chat_mutes (uuid TEXT PRIMARY KEY, until INTEGER NOT NULL, reason TEXT, actor TEXT, created INTEGER NOT NULL)"));

    /**
     * Saved chat preferences. {@code membership} maps a channel id to true (joined) or false (left on purpose);
     * channels without an entry follow their auto-join setting.
     */
    record State(String active, boolean spy, boolean mentions, boolean privateMessages, Map<String, Boolean> membership,
                 Set<UUID> ignored) {
    }

    record Mute(UUID uuid, long until, String reason, String actor) {
        boolean active() {
            return until == 0 || until > System.currentTimeMillis();
        }
    }

    private final Database database;

    ChatStore(Database database) {
        this.database = database;
    }

    CompletableFuture<List<ChatChannel>> customChannels(String format) {
        return database.query(c -> {
            List<ChatChannel> channels = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT id, letter, color, owner, password_hash, range FROM chat_channels");
                 ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    String owner = rs.getString(4);
                    channels.add(new ChatChannel(rs.getString(1), rs.getString(2), rs.getString(3), format, "", rs.getInt(6),
                            false, false, true, rs.getString(5), owner == null ? null : UUID.fromString(owner), true));
                }
            }
            return channels;
        });
    }

    CompletableFuture<Void> saveChannel(ChatChannel channel) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO chat_channels(id, letter, color, owner, password_hash, "
                    + "range, created) VALUES(?, ?, ?, ?, ?, ?, ?)")) {
                s.setString(1, channel.key());
                s.setString(2, channel.letter());
                s.setString(3, channel.color());
                s.setString(4, channel.owner() == null ? null : channel.owner().toString());
                s.setString(5, channel.passwordHash());
                s.setInt(6, channel.range());
                s.setLong(7, System.currentTimeMillis());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> deleteChannel(String id) {
        return database.transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM chat_channels WHERE id = ?")) {
                s.setString(1, id);
                s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("DELETE FROM chat_members WHERE channel = ?")) {
                s.setString(1, id);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<State> state(UUID uuid) {
        return database.query(c -> {
            String active = null;
            boolean spy = false;
            boolean mentions = true;
            boolean privateMessages = true;
            try (PreparedStatement s = c.prepareStatement("SELECT active, spy, mentions, private_messages FROM chat_state WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next()) {
                        active = rs.getString(1);
                        spy = rs.getInt(2) != 0;
                        mentions = rs.getInt(3) != 0;
                        privateMessages = rs.getInt(4) != 0;
                    }
                }
            }
            Map<String, Boolean> membership = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT channel, joined FROM chat_members WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        membership.put(rs.getString(1), rs.getInt(2) != 0);
                    }
                }
            }
            Set<UUID> ignored = new HashSet<>();
            try (PreparedStatement s = c.prepareStatement("SELECT other FROM chat_ignores WHERE owner = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        ignored.add(UUID.fromString(rs.getString(1)));
                    }
                }
            }
            return new State(active, spy, mentions, privateMessages, membership, ignored);
        });
    }

    CompletableFuture<Void> saveState(UUID uuid, String active, boolean spy, boolean mentions, boolean privateMessages) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO chat_state(uuid, active, spy, mentions, private_messages) "
                    + "VALUES(?, ?, ?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET active = excluded.active, spy = excluded.spy, "
                    + "mentions = excluded.mentions, private_messages = excluded.private_messages")) {
                s.setString(1, uuid.toString());
                s.setString(2, active);
                s.setInt(3, spy ? 1 : 0);
                s.setInt(4, mentions ? 1 : 0);
                s.setInt(5, privateMessages ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> setMember(UUID uuid, String channel, boolean joined) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO chat_members(uuid, channel, joined) VALUES(?, ?, ?)")) {
                s.setString(1, uuid.toString());
                s.setString(2, channel);
                s.setInt(3, joined ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> setIgnored(UUID owner, UUID other, boolean ignored) {
        return database.query(c -> {
            String sql = ignored ? "INSERT OR IGNORE INTO chat_ignores(owner, other) VALUES(?, ?)"
                    : "DELETE FROM chat_ignores WHERE owner = ? AND other = ?";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, owner.toString());
                s.setString(2, other.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Map<UUID, Mute>> mutes() {
        return database.query(c -> {
            Map<UUID, Mute> mutes = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT uuid, until, reason, actor FROM chat_mutes");
                 ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString(1));
                    mutes.put(uuid, new Mute(uuid, rs.getLong(2), rs.getString(3), rs.getString(4)));
                }
            }
            return mutes;
        });
    }

    CompletableFuture<Void> saveMute(Mute mute) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO chat_mutes(uuid, until, reason, actor, created) "
                    + "VALUES(?, ?, ?, ?, ?)")) {
                s.setString(1, mute.uuid().toString());
                s.setLong(2, mute.until());
                s.setString(3, mute.reason());
                s.setString(4, mute.actor());
                s.setLong(5, System.currentTimeMillis());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> deleteMute(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM chat_mutes WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                s.executeUpdate();
            }
            return null;
        });
    }
}
