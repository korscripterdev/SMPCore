package team.korscripterdev.smpcore.feature.home;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class HomeStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE homes (owner TEXT NOT NULL, name TEXT NOT NULL, name_lower TEXT NOT NULL, world TEXT NOT NULL, "
                    + "x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, icon TEXT, "
                    + "public INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, visits INTEGER NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (owner, name_lower))"));

    record Home(UUID owner, String name, String world, double x, double y, double z, float yaw, float pitch,
                String icon, boolean shared, long created, int visits) {

        Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        String key() {
            return name.toLowerCase(Locale.ROOT);
        }

        Home withName(String newName) {
            return new Home(owner, newName, world, x, y, z, yaw, pitch, icon, shared, created, visits);
        }

        Home withIcon(String newIcon) {
            return new Home(owner, name, world, x, y, z, yaw, pitch, newIcon, shared, created, visits);
        }

        Home withShared(boolean value) {
            return new Home(owner, name, world, x, y, z, yaw, pitch, icon, value, created, visits);
        }

        Home visited() {
            return new Home(owner, name, world, x, y, z, yaw, pitch, icon, shared, created, visits + 1);
        }

        static Home at(UUID owner, String name, Location location, Home previous) {
            return new Home(owner, name, location.getWorld().getName(), location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch(), previous == null ? null : previous.icon(),
                    previous != null && previous.shared(), previous == null ? System.currentTimeMillis() : previous.created(),
                    previous == null ? 0 : previous.visits());
        }
    }

    private final Database database;

    HomeStore(Database database) {
        this.database = database;
    }

    CompletableFuture<List<Home>> load(UUID owner) {
        return database.query(c -> {
            List<Home> homes = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT name, world, x, y, z, yaw, pitch, icon, public, created, visits "
                    + "FROM homes WHERE owner = ? ORDER BY name_lower")) {
                s.setString(1, owner.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        homes.add(new Home(owner, rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                rs.getDouble(5), rs.getFloat(6), rs.getFloat(7), rs.getString(8), rs.getInt(9) != 0,
                                rs.getLong(10), rs.getInt(11)));
                    }
                }
            }
            return homes;
        });
    }

    CompletableFuture<Void> save(Home home) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO homes(owner, name, name_lower, world, x, y, z, yaw, pitch, "
                    + "icon, public, created, visits) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(owner, name_lower) "
                    + "DO UPDATE SET name = excluded.name, world = excluded.world, x = excluded.x, y = excluded.y, z = excluded.z, "
                    + "yaw = excluded.yaw, pitch = excluded.pitch, icon = excluded.icon, public = excluded.public, visits = excluded.visits")) {
                s.setString(1, home.owner().toString());
                s.setString(2, home.name());
                s.setString(3, home.key());
                s.setString(4, home.world());
                s.setDouble(5, home.x());
                s.setDouble(6, home.y());
                s.setDouble(7, home.z());
                s.setFloat(8, home.yaw());
                s.setFloat(9, home.pitch());
                s.setString(10, home.icon());
                s.setInt(11, home.shared() ? 1 : 0);
                s.setLong(12, home.created());
                s.setInt(13, home.visits());
                s.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> delete(UUID owner, String name) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM homes WHERE owner = ? AND name_lower = ?")) {
                s.setString(1, owner.toString());
                s.setString(2, name.toLowerCase(Locale.ROOT));
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Renames inside one transaction so a crash cannot leave both or neither of the two names. */
    CompletableFuture<Void> rename(Home home, String newName) {
        return database.transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE homes SET name = ?, name_lower = ? WHERE owner = ? AND name_lower = ?")) {
                s.setString(1, newName);
                s.setString(2, newName.toLowerCase(Locale.ROOT));
                s.setString(3, home.owner().toString());
                s.setString(4, home.key());
                s.executeUpdate();
            }
            return null;
        });
    }
}
