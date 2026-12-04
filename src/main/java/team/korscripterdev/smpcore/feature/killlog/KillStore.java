package team.korscripterdev.smpcore.feature.killlog;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class KillStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE kill_log (id INTEGER PRIMARY KEY AUTOINCREMENT, killer TEXT NOT NULL, victim TEXT NOT NULL, weapon TEXT, "
                    + "world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, time INTEGER NOT NULL, counted INTEGER NOT NULL)",
            "CREATE INDEX kill_log_killer ON kill_log(killer)",
            "CREATE INDEX kill_log_victim ON kill_log(victim)",
            "CREATE TABLE kill_stats (uuid TEXT PRIMARY KEY, kills INTEGER NOT NULL DEFAULT 0, deaths INTEGER NOT NULL DEFAULT 0, "
                    + "best_streak INTEGER NOT NULL DEFAULT 0)"));

    record Entry(UUID killer, UUID victim, String weapon, String world, int x, int y, int z, long time, boolean counted) {
    }

    record Stats(int kills, int deaths, int bestStreak) {

        /** Kills per death, with deaths counted as at least one. */
        double ratio() {
            return deaths == 0 ? kills : (double) kills / deaths;
        }
    }

    private final Database database;

    KillStore(Database database) {
        this.database = database;
    }

    /** Records a player kill. When {@code counted} is false (repeat kill) it is logged but not added to the stats. */
    CompletableFuture<Void> kill(Entry entry, int streak) {
        return database.transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO kill_log(killer, victim, weapon, world, x, y, z, time, counted) "
                    + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                s.setString(1, entry.killer().toString());
                s.setString(2, entry.victim().toString());
                s.setString(3, entry.weapon());
                s.setString(4, entry.world());
                s.setInt(5, entry.x());
                s.setInt(6, entry.y());
                s.setInt(7, entry.z());
                s.setLong(8, entry.time());
                s.setInt(9, entry.counted() ? 1 : 0);
                s.executeUpdate();
            }
            if (entry.counted()) {
                try (PreparedStatement s = c.prepareStatement("INSERT INTO kill_stats(uuid, kills, best_streak) VALUES(?, 1, ?) "
                        + "ON CONFLICT(uuid) DO UPDATE SET kills = kills + 1, best_streak = MAX(best_streak, excluded.best_streak)")) {
                    s.setString(1, entry.killer().toString());
                    s.setInt(2, streak);
                    s.executeUpdate();
                }
            }
            return null;
        });
    }

    CompletableFuture<Void> death(UUID victim) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO kill_stats(uuid, deaths) VALUES(?, 1) "
                    + "ON CONFLICT(uuid) DO UPDATE SET deaths = deaths + 1")) {
                s.setString(1, victim.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Stats> stats(UUID uuid) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT kills, deaths, best_streak FROM kill_stats WHERE uuid = ?")) {
                s.setString(1, uuid.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3)) : new Stats(0, 0, 0);
                }
            }
        });
    }

    CompletableFuture<List<Entry>> recent(UUID uuid, int limit) {
        return database.query(c -> {
            List<Entry> entries = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT killer, victim, weapon, world, x, y, z, time, counted FROM kill_log "
                    + "WHERE killer = ? OR victim = ? ORDER BY id DESC LIMIT ?")) {
                s.setString(1, uuid.toString());
                s.setString(2, uuid.toString());
                s.setInt(3, limit);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        entries.add(new Entry(UUID.fromString(rs.getString(1)), UUID.fromString(rs.getString(2)), rs.getString(3),
                                rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getLong(8), rs.getInt(9) != 0));
                    }
                }
            }
            return entries;
        });
    }

    record Top(UUID uuid, int kills, int deaths) {
    }

    CompletableFuture<List<Top>> top(int limit) {
        return database.query(c -> {
            List<Top> top = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT uuid, kills, deaths FROM kill_stats WHERE kills > 0 "
                    + "ORDER BY kills DESC, deaths ASC LIMIT ?")) {
                s.setInt(1, limit);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        top.add(new Top(UUID.fromString(rs.getString(1)), rs.getInt(2), rs.getInt(3)));
                    }
                }
            }
            return top;
        });
    }
}
