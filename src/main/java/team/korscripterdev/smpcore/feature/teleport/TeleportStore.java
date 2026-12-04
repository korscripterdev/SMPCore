package team.korscripterdev.smpcore.feature.teleport;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class TeleportStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE teleport_points (kind TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, "
                    + "y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, icon TEXT, created_by TEXT, "
                    + "created INTEGER NOT NULL, PRIMARY KEY (kind, name))",
            "CREATE TABLE teleport_settings (uuid TEXT PRIMARY KEY, accepting INTEGER NOT NULL DEFAULT 1, "
                    + "auto_accept TEXT NOT NULL DEFAULT 'off', sound INTEGER NOT NULL DEFAULT 1, notify INTEGER NOT NULL DEFAULT 1)",
            "CREATE TABLE teleport_lists (owner TEXT NOT NULL, kind TEXT NOT NULL, other TEXT NOT NULL, PRIMARY KEY (owner, kind, other))",
            "CREATE TABLE teleport_history (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, time INTEGER NOT NULL, "
                    + "category TEXT NOT NULL, from_world TEXT, from_x REAL, from_y REAL, from_z REAL, to_world TEXT, to_x REAL, "
                    + "to_y REAL, to_z REAL)",
            "CREATE INDEX teleport_history_player ON teleport_history(uuid, id)"));

    record Point(String kind, String name, String world, double x, double y, double z, float yaw, float pitch, String icon) {

        Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        static Point of(String kind, String name, Location location, String icon) {
            return new Point(kind, name, location.getWorld().getName(), location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch(), icon);
        }
    }

    record PlayerSettings(boolean accepting, String autoAccept, boolean sound, boolean alerts) {
        static PlayerSettings defaults(String autoAccept) {
            return new PlayerSettings(true, autoAccept, true, true);
        }
    }

    record HistoryEntry(long time, String category, String fromWorld, double fromX, double fromY, double fromZ,
                        String toWorld, double toX, double toY, double toZ) {
    }

    private final Database database;

    TeleportStore(Database database) {
        this.database = database;
    }

    CompletableFuture<List<Point>> points(String kind) {
        return database.query(c -> {
            List<Point> points = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT name, world, x, y, z, yaw, pitch, icon FROM teleport_points WHERE kind = ? ORDER BY name")) {
                s.setString(1, kind);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        points.add(new Point(kind, rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                rs.getDouble(5), rs.getFloat(6), rs.getFloat(7), rs.getString(8)));
                    }
                }
            }
            return points;
        });
    }

    CompletableFuture<Void> savePoint(Point point, String createdBy) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO teleport_points(kind, name, world, x, y, z, yaw, pitch, icon, created_by, created) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(kind, name) DO UPDATE SET world = excluded.world, "
                            + "x = excluded.x, y = excluded.y, z = excluded.z, yaw = excluded.yaw, pitch = excluded.pitch, "
                            + "icon = COALESCE(excluded.icon, teleport_points.icon)")) {
                s.setString(1, point.kind());
                s.setString(2, point.name());
                s.setString(3, point.world());
                s.setDouble(4, point.x());
                s.setDouble(5, point.y());
                s.setDouble(6, point.z());
                s.setFloat(7, point.yaw());
                s.setFloat(8, point.pitch());
                s.setString(9, point.icon());
                s.setString(10, createdBy);
                s.setLong(11, System.currentTimeMillis());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Boolean> deletePoint(String kind, String name) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM teleport_points WHERE kind = ? AND name = ?")) {
                s.setString(1, kind);
                s.setString(2, name);
                return s.executeUpdate() > 0;
            }
        });
    }

    CompletableFuture<PlayerSettings> settings(UUID uuid, String defaultAutoAccept) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT accepting, auto_accept, sound, notify FROM teleport_settings WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next()) {
                        return new PlayerSettings(rs.getInt(1) != 0, rs.getString(2), rs.getInt(3) != 0, rs.getInt(4) != 0);
                    }
                }
            }
            return PlayerSettings.defaults(defaultAutoAccept);
        });
    }

    CompletableFuture<Void> saveSettings(UUID uuid, PlayerSettings settings) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO teleport_settings(uuid, accepting, auto_accept, sound, notify) VALUES(?, ?, ?, ?, ?) "
                            + "ON CONFLICT(uuid) DO UPDATE SET accepting = excluded.accepting, auto_accept = excluded.auto_accept, "
                            + "sound = excluded.sound, notify = excluded.notify")) {
                s.setString(1, uuid.toString());
                s.setInt(2, settings.accepting() ? 1 : 0);
                s.setString(3, settings.autoAccept());
                s.setInt(4, settings.sound() ? 1 : 0);
                s.setInt(5, settings.alerts() ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> resetSettings(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM teleport_settings WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Set<UUID>> list(UUID owner, String kind) {
        return database.query(c -> {
            Set<UUID> result = new HashSet<>();
            try (PreparedStatement s = c.prepareStatement("SELECT other FROM teleport_lists WHERE owner = ? AND kind = ?")) {
                s.setString(1, owner.toString());
                s.setString(2, kind);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        result.add(UUID.fromString(rs.getString(1)));
                    }
                }
            }
            return result;
        });
    }

    CompletableFuture<Boolean> setListed(UUID owner, String kind, UUID other, boolean listed) {
        return database.query(c -> {
            String sql = listed ? "INSERT OR IGNORE INTO teleport_lists(owner, kind, other) VALUES(?, ?, ?)"
                    : "DELETE FROM teleport_lists WHERE owner = ? AND kind = ? AND other = ?";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, owner.toString());
                s.setString(2, kind);
                s.setString(3, other.toString());
                return s.executeUpdate() > 0;
            }
        });
    }

    CompletableFuture<Void> record(UUID uuid, String category, Location from, Location to, int limit) {
        return database.query(c -> {
            insertHistory(c, uuid, category, from, to);
            if (limit > 0) {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM teleport_history WHERE uuid = ? AND id NOT IN "
                        + "(SELECT id FROM teleport_history WHERE uuid = ? ORDER BY id DESC LIMIT ?)")) {
                    s.setString(1, uuid.toString());
                    s.setString(2, uuid.toString());
                    s.setInt(3, limit);
                    s.executeUpdate();
                }
            }
            return null;
        });
    }

    private static void insertHistory(Connection c, UUID uuid, String category, Location from, Location to) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO teleport_history(uuid, time, category, from_world, from_x, "
                + "from_y, from_z, to_world, to_x, to_y, to_z) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            s.setString(1, uuid.toString());
            s.setLong(2, System.currentTimeMillis());
            s.setString(3, category);
            s.setString(4, from.getWorld().getName());
            s.setDouble(5, from.getX());
            s.setDouble(6, from.getY());
            s.setDouble(7, from.getZ());
            s.setString(8, to.getWorld().getName());
            s.setDouble(9, to.getX());
            s.setDouble(10, to.getY());
            s.setDouble(11, to.getZ());
            s.executeUpdate();
        }
    }

    CompletableFuture<List<HistoryEntry>> history(UUID uuid, int offset, int limit) {
        return database.query(c -> {
            List<HistoryEntry> result = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT time, category, from_world, from_x, from_y, from_z, to_world, "
                    + "to_x, to_y, to_z FROM teleport_history WHERE uuid = ? ORDER BY id DESC LIMIT ? OFFSET ?")) {
                s.setString(1, uuid.toString());
                s.setInt(2, limit);
                s.setInt(3, offset);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        result.add(new HistoryEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getDouble(4),
                                rs.getDouble(5), rs.getDouble(6), rs.getString(7), rs.getDouble(8), rs.getDouble(9), rs.getDouble(10)));
                    }
                }
            }
            return result;
        });
    }

    CompletableFuture<java.util.Map<String, Integer>> stats(UUID uuid) {
        return database.query(c -> {
            java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT category, COUNT(*) FROM teleport_history WHERE uuid = ? GROUP BY category")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        counts.put(rs.getString(1), rs.getInt(2));
                    }
                }
            }
            return counts;
        });
    }
}
