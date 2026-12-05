package team.korscripterdev.smpcore.feature.guild;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Guilds in SQLite. Everything is read once when the module starts; after that each change is written in the order
 * it happened on the database thread. Values are copied before the write is queued, so later changes in memory do
 * not leak into an earlier write.
 */
final class GuildStore implements GuildService.Persistence {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE guilds (id INTEGER PRIMARY KEY, name TEXT NOT NULL, tag TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', "
                    + "created INTEGER NOT NULL, open INTEGER NOT NULL DEFAULT 0, friendly_fire INTEGER NOT NULL DEFAULT 0, "
                    + "bank INTEGER NOT NULL DEFAULT 0, home_world TEXT, home_x REAL, home_y REAL, home_z REAL, home_yaw REAL, home_pitch REAL)",
            "CREATE TABLE guild_members (uuid TEXT PRIMARY KEY, guild INTEGER NOT NULL, role TEXT NOT NULL, joined INTEGER NOT NULL)",
            "CREATE INDEX guild_members_guild ON guild_members(guild)",
            "CREATE TABLE guild_allies (a INTEGER NOT NULL, b INTEGER NOT NULL, PRIMARY KEY (a, b))"));

    private final Database database;

    GuildStore(Database database) {
        this.database = database;
    }

    /** Blocks; only called while the module starts. */
    List<Guild> loadAll() {
        return database.sync(c -> {
            Map<Integer, Guild> guilds = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT id, name, tag, description, created, open, friendly_fire, bank, "
                    + "home_world, home_x, home_y, home_z, home_yaw, home_pitch FROM guilds"); ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    Guild guild = new Guild(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getLong(5));
                    guild.description = rs.getString(4);
                    guild.open = rs.getInt(6) != 0;
                    guild.friendlyFire = rs.getInt(7) != 0;
                    guild.bank = rs.getLong(8);
                    String world = rs.getString(9);
                    if (world != null) {
                        guild.home = new Guild.Home(world, rs.getDouble(10), rs.getDouble(11), rs.getDouble(12),
                                rs.getFloat(13), rs.getFloat(14));
                    }
                    guilds.put(guild.id, guild);
                }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT uuid, guild, role, joined FROM guild_members"); ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    Guild guild = guilds.get(rs.getInt(2));
                    GuildRole role = GuildRole.parse(rs.getString(3));
                    if (guild != null && role != null) {
                        guild.put(new Guild.Member(UUID.fromString(rs.getString(1)), role, rs.getLong(4)));
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT a, b FROM guild_allies"); ResultSet rs = s.executeQuery()) {
                Map<Integer, Set<Integer>> allies = new HashMap<>();
                while (rs.next()) {
                    allies.computeIfAbsent(rs.getInt(1), k -> new HashSet<>()).add(rs.getInt(2));
                    allies.computeIfAbsent(rs.getInt(2), k -> new HashSet<>()).add(rs.getInt(1));
                }
                allies.forEach((id, set) -> {
                    Guild guild = guilds.get(id);
                    if (guild != null) {
                        set.retainAll(guilds.keySet());
                        guild.allies = Set.copyOf(set);
                    }
                });
            }
            // a guild without members (for example after a crash between two writes) is of no use to anyone
            List<Guild> result = new ArrayList<>();
            for (Guild guild : guilds.values()) {
                if (guild.size() > 0) {
                    result.add(guild);
                }
            }
            return result;
        });
    }

    @Override
    public void saveGuild(Guild guild) {
        int id = guild.id;
        String name = guild.name;
        String tag = guild.tag;
        String description = guild.description;
        long created = guild.created;
        boolean open = guild.open;
        boolean friendlyFire = guild.friendlyFire;
        long bank = guild.bank;
        Guild.Home home = guild.home;
        database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO guilds(id, name, tag, description, created, open, friendly_fire, bank, "
                    + "home_world, home_x, home_y, home_z, home_yaw, home_pitch) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "ON CONFLICT(id) DO UPDATE SET name = excluded.name, tag = excluded.tag, description = excluded.description, "
                    + "open = excluded.open, friendly_fire = excluded.friendly_fire, bank = excluded.bank, home_world = excluded.home_world, "
                    + "home_x = excluded.home_x, home_y = excluded.home_y, home_z = excluded.home_z, home_yaw = excluded.home_yaw, "
                    + "home_pitch = excluded.home_pitch")) {
                s.setInt(1, id);
                s.setString(2, name);
                s.setString(3, tag);
                s.setString(4, description);
                s.setLong(5, created);
                s.setInt(6, open ? 1 : 0);
                s.setInt(7, friendlyFire ? 1 : 0);
                s.setLong(8, bank);
                if (home == null) {
                    s.setNull(9, Types.VARCHAR);
                    for (int i = 10; i <= 14; i++) {
                        s.setNull(i, Types.REAL);
                    }
                } else {
                    s.setString(9, home.world());
                    s.setDouble(10, home.x());
                    s.setDouble(11, home.y());
                    s.setDouble(12, home.z());
                    s.setFloat(13, home.yaw());
                    s.setFloat(14, home.pitch());
                }
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public void deleteGuild(int id) {
        database.transaction(c -> {
            update(c, "DELETE FROM guild_members WHERE guild = ?", id);
            update(c, "DELETE FROM guild_allies WHERE a = ? OR b = ?", id, id);
            update(c, "DELETE FROM guilds WHERE id = ?", id);
            return null;
        });
    }

    @Override
    public void saveMember(int guild, Guild.Member member) {
        database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO guild_members(uuid, guild, role, joined) VALUES(?, ?, ?, ?) "
                    + "ON CONFLICT(uuid) DO UPDATE SET guild = excluded.guild, role = excluded.role, joined = excluded.joined")) {
                s.setString(1, member.uuid().toString());
                s.setInt(2, guild);
                s.setString(3, member.role().id());
                s.setLong(4, member.joined());
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public void deleteMember(UUID player) {
        database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM guild_members WHERE uuid = ?")) {
                s.setString(1, player.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public void saveAlly(int a, int b) {
        database.query(c -> update(c, "INSERT OR IGNORE INTO guild_allies(a, b) VALUES(?, ?)", a, b));
    }

    @Override
    public void deleteAlly(int a, int b) {
        database.query(c -> update(c, "DELETE FROM guild_allies WHERE a = ? AND b = ?", a, b));
    }

    private static Void update(Connection c, String sql, int... values) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                s.setInt(i + 1, values[i]);
            }
            s.executeUpdate();
        }
        return null;
    }
}
