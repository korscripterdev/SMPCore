package team.korscripterdev.smpcore.feature.combat;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class CombatStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE combat_zones (name TEXT PRIMARY KEY, display TEXT NOT NULL, world TEXT NOT NULL, min_x INTEGER NOT NULL, "
                    + "min_y INTEGER NOT NULL, min_z INTEGER NOT NULL, max_x INTEGER NOT NULL, max_y INTEGER NOT NULL, max_z INTEGER NOT NULL)",
            "CREATE TABLE combat_pvp (uuid TEXT PRIMARY KEY, enabled INTEGER NOT NULL)",
            "CREATE TABLE combat_stats (uuid TEXT PRIMARY KEY, tags INTEGER NOT NULL DEFAULT 0, combat_logs INTEGER NOT NULL DEFAULT 0)"));

    private final Database database;

    CombatStore(Database database) {
        this.database = database;
    }

    CompletableFuture<List<CombatZone>> zones() {
        return database.query(c -> {
            List<CombatZone> zones = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT display, world, min_x, min_y, min_z, max_x, max_y, max_z FROM combat_zones");
                 ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    zones.add(new CombatZone(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                            rs.getInt(6), rs.getInt(7), rs.getInt(8)));
                }
            }
            return zones;
        });
    }

    CompletableFuture<Void> saveZone(CombatZone zone) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO combat_zones(name, display, world, min_x, min_y, min_z, "
                    + "max_x, max_y, max_z) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                s.setString(1, zone.key());
                s.setString(2, zone.name());
                s.setString(3, zone.world());
                s.setInt(4, zone.minX());
                s.setInt(5, zone.minY());
                s.setInt(6, zone.minZ());
                s.setInt(7, zone.maxX());
                s.setInt(8, zone.maxY());
                s.setInt(9, zone.maxZ());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> deleteZone(String key) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM combat_zones WHERE name = ?")) {
                s.setString(1, key);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Saved PvP choice, or null when the player never changed it. */
    CompletableFuture<Boolean> pvp(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT enabled FROM combat_pvp WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? rs.getInt(1) != 0 : null;
                }
            }
        });
    }

    CompletableFuture<Void> savePvp(UUID uuid, boolean enabled) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO combat_pvp(uuid, enabled) VALUES(?, ?)")) {
                s.setString(1, uuid.toString());
                s.setInt(2, enabled ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> count(UUID uuid, boolean combatLog) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO combat_stats(uuid, tags, combat_logs) VALUES(?, ?, ?) "
                    + "ON CONFLICT(uuid) DO UPDATE SET tags = tags + excluded.tags, combat_logs = combat_logs + excluded.combat_logs")) {
                s.setString(1, uuid.toString());
                s.setInt(2, combatLog ? 0 : 1);
                s.setInt(3, combatLog ? 1 : 0);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Tags and combat logs of a player. */
    CompletableFuture<int[]> stats(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT tags, combat_logs FROM combat_stats WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? new int[]{rs.getInt(1), rs.getInt(2)} : new int[]{0, 0};
                }
            }
        });
    }
}
