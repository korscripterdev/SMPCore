package team.korscripterdev.smpcore.interactive;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The chat button mode each player picked, kept in memory and stored in the interactive_preferences table.
 */
public final class DisplayPreferences {

    public static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE interactive_preferences (uuid TEXT PRIMARY KEY, mode TEXT NOT NULL)"));

    private final Database database;
    private final Map<UUID, DisplayMode> modes = new ConcurrentHashMap<>();

    public DisplayPreferences(Database database) {
        this.database = database;
    }

    public void loadAll() {
        database.sync(c -> {
            try (PreparedStatement statement = c.prepareStatement("SELECT uuid, mode FROM interactive_preferences");
                 ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString(1));
                    DisplayMode.parse(rs.getString(2)).ifPresent(mode -> modes.put(uuid, mode));
                }
            }
            return null;
        });
    }

    public Optional<DisplayMode> get(UUID player) {
        return Optional.ofNullable(modes.get(player));
    }

    /** Stores the player's mode; {@code null} goes back to the server default. */
    public CompletableFuture<Void> set(UUID player, DisplayMode mode) {
        if (mode == null) {
            modes.remove(player);
        } else {
            modes.put(player, mode);
        }
        return database.query(c -> {
            String sql = mode == null ? "DELETE FROM interactive_preferences WHERE uuid = ?"
                    : "INSERT INTO interactive_preferences(uuid, mode) VALUES(?, ?) ON CONFLICT(uuid) DO UPDATE SET mode = excluded.mode";
            try (PreparedStatement statement = c.prepareStatement(sql)) {
                statement.setString(1, player.toString());
                if (mode != null) {
                    statement.setString(2, mode.id());
                }
                statement.executeUpdate();
            }
            return null;
        });
    }
}
