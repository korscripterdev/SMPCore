package team.korscripterdev.smpcore.feature.guild;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuildServiceTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();
    private static final UUID D = UUID.randomUUID();

    @TempDir
    Path directory;
    Database database;

    @AfterEach
    void close() {
        if (database != null) {
            database.close();
        }
    }

    /** A guild "Knights" [KN] owned by A with the given members. */
    private static GuildService guild(UUID... members) {
        GuildService service = new GuildService();
        assertEquals(GuildService.Result.OK, service.create(A, "Knights", "KN", 0, false));
        for (UUID member : members) {
            assertEquals(GuildService.Result.OK, service.invite(A, member, 0, 1000, 20));
            assertEquals(GuildService.Result.OK, service.accept(member, service.findInvite(member, null, 1), 1, 20));
        }
        return service;
    }

    @Test
    void namesAndTagsAreCheckedAndUnique() {
        GuildService service = guild();
        assertEquals(GuildService.Result.ALREADY_IN_GUILD, service.canCreate(A, "Other", "OT"));
        assertEquals(GuildService.Result.NAME_TAKEN, service.canCreate(B, "knights", "XX"));
        assertEquals(GuildService.Result.TAG_TAKEN, service.canCreate(B, "Lancers", "kn"));
        // a name may not equal another guild's tag either, so lookups by name or tag stay unambiguous
        assertEquals(GuildService.Result.OK, service.create(D, "Rangers", "RNG", 0, false));
        assertEquals(GuildService.Result.NAME_TAKEN, service.canCreate(B, "rng", "XY"));
        assertEquals(GuildService.Result.NAME_INVALID, service.canCreate(B, "ab", "AB"));
        assertEquals(GuildService.Result.NAME_INVALID, service.canCreate(B, "bad!name", "AB"));
        assertEquals(GuildService.Result.TAG_INVALID, service.canCreate(B, "Lancers", "L"));
        assertEquals(GuildService.Result.TAG_INVALID, service.canCreate(B, "Lancers", "LA N"));
        assertEquals(GuildService.Result.OK, service.canCreate(B, "기사단 둘", "기사"));
        assertNotNull(service.byName("kn"));
        assertNotNull(service.byName("KNIGHTS"));
    }

    @Test
    void invitationsJoinAndRespectTheLimit() {
        GuildService service = guild(B);
        assertTrue(service.sameGuild(A, B));
        assertEquals(List.of(A, B), service.guildMembers(B));
        assertEquals(GuildService.Result.NO_PERMISSION, service.invite(B, C, 0, 1000, 20));
        assertEquals(GuildService.Result.FULL, service.invite(A, C, 0, 1000, 2));
        assertEquals(GuildService.Result.OK, service.invite(A, C, 0, 1000, 3));
        assertEquals(GuildService.Result.ALREADY_INVITED, service.invite(A, C, 0, 1000, 3));
        assertNull(service.findInvite(C, null, 1000), "expired");
        GuildService.Invite invite = service.findInvite(C, null, 1);
        assertTrue(service.deny(C, invite));
        assertEquals(GuildService.Result.NO_INVITE, service.accept(C, service.findInvite(C, null, 2), 2, 3));

        assertEquals(GuildService.Result.CLOSED, service.join(D, service.of(A), 0, 20));
        service.of(A).open = true;
        assertEquals(GuildService.Result.OK, service.join(D, service.of(A), 0, 20));
    }

    @Test
    void ranksDecideWhoMayDoWhat() {
        GuildService service = guild(B, C, D);
        assertEquals(GuildService.Result.NO_PERMISSION, service.kick(B, C));
        assertEquals(GuildService.Result.OK, service.promote(A, B));
        assertEquals(GuildRole.OFFICER, service.of(A).role(B));
        assertEquals(GuildService.Result.RANK_TOO_HIGH, service.promote(A, B), "only one owner");
        // officers kick members but cannot touch other officers or promote
        assertEquals(GuildService.Result.OK, service.kick(B, D));
        assertNull(service.of(D));
        assertEquals(GuildService.Result.NO_PERMISSION, service.promote(B, C));
        assertEquals(GuildService.Result.OK, service.promote(A, C));
        assertEquals(GuildService.Result.RANK_TOO_HIGH, service.kick(B, C));
        assertEquals(GuildService.Result.RANK_TOO_HIGH, service.kick(B, A));
        assertEquals(GuildService.Result.OK, service.demote(A, C));
        assertEquals(GuildService.Result.RANK_TOO_HIGH, service.demote(A, C), "members cannot go lower");

        assertEquals(GuildService.Result.OK, service.transfer(A, C));
        assertEquals(C, service.of(A).owner());
        assertEquals(GuildRole.OFFICER, service.of(A).role(A));
        // owner first, then officers by the time they joined
        assertEquals(List.of(C, A, B), service.guildMembers(A));
    }

    @Test
    void ownersLeaveOnlyWhenAlone() {
        GuildService service = guild(B);
        GuildService.Leave owner = service.leave(A);
        assertFalse(owner.disbanded());
        assertNotNull(service.of(A), "the owner of a guild with members stays");
        assertFalse(service.leave(B).disbanded());
        assertNull(service.of(B));
        assertTrue(service.leave(A).disbanded());
        assertNull(service.byName("KN"));
    }

    @Test
    void rolePermissionsComeFromTheSettings() throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("roles:\n  officer: [invite]\n  member: [invite, withdraw, nonsense]\nname-length:\n  min: 2\n  max: 5\n");
        SettingsReader reader = new SettingsReader(yaml, "test");
        GuildSettings settings = GuildSettings.read(reader);
        assertEquals(1, reader.problems().size(), reader.problems().toString());
        GuildService service = new GuildService();
        service.rules(settings.rules());
        service.create(A, "Kn", "KN", 0, false);
        assertEquals(GuildService.Result.NAME_INVALID, service.canCreate(B, "Toolong", "TL"));
        service.invite(A, B, 0, 1000, 20);
        service.accept(B, service.findInvite(B, null, 1), 1, 20);
        assertTrue(service.can(B, GuildAction.WITHDRAW));
        assertFalse(service.can(B, GuildAction.KICK));
        assertEquals(GuildService.Result.OK, service.invite(B, C, 0, 1000, 20));
    }

    @Test
    void bankNeverGoesBelowZero() {
        GuildService service = guild(B);
        int id = service.of(A).id;
        assertEquals(GuildService.Result.OK, service.deposit(id, 500));
        assertEquals(GuildService.Result.NOT_ENOUGH_MONEY, service.withdraw(A, 501));
        assertEquals(GuildService.Result.NO_PERMISSION, service.withdraw(B, 100));
        assertEquals(GuildService.Result.OK, service.withdraw(A, 500));
        assertEquals(0, service.of(A).bank);
        assertEquals(GuildService.Result.NOT_ENOUGH_MONEY, service.deposit(id, -5));
        assertEquals(GuildService.Result.NO_GUILD, service.deposit(999, 5));
    }

    @Test
    void alliancesNeedBothSidesAndRespectTheLimit() {
        GuildService service = guild();
        service.create(B, "Lancers", "LA", 0, false);
        service.create(C, "Archers", "AR", 0, false);
        Guild knights = service.of(A);
        Guild lancers = service.of(B);
        assertEquals(GuildService.Result.SAME_GUILD, service.ally(A, knights, 0, 100));
        assertEquals(GuildService.Result.ALLY_REQUESTED, service.ally(A, lancers, 0, 100));
        assertFalse(service.allied(A, B));
        assertEquals(GuildService.Result.ALLIED, service.ally(B, knights, 1, 100));
        assertTrue(service.allied(A, B));
        assertEquals(GuildService.Result.ALREADY_ALLIED, service.ally(A, lancers, 2, 100));
        // an expired request does not form an alliance
        assertEquals(GuildService.Result.ALLY_REQUESTED, service.ally(C, knights, 0, 10));
        assertEquals(GuildService.Result.ALLY_REQUESTED, service.ally(A, service.of(C), 20, 100));
        assertFalse(service.allied(A, C));

        assertEquals(GuildService.Result.OK, service.unally(B, knights));
        assertFalse(service.allied(A, B));
        assertEquals(GuildService.Result.NOT_ALLIED, service.unally(B, knights));

        service.ally(A, lancers, 30, 100);
        service.ally(B, knights, 31, 100);
        service.disband(lancers.id);
        assertTrue(knights.allies.isEmpty(), "disbanding removes the alliance");
    }

    @Test
    void everythingSurvivesARestart() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(directory.resolve("guilds.db"));
        database.migrate("guild", GuildStore.MIGRATIONS);
        GuildStore store = new GuildStore(database);

        GuildService service = new GuildService();
        service.persistence(store);
        service.create(A, "Knights", "KN", 5, true);
        service.create(C, "Lancers", "LA", 6, false);
        service.invite(A, B, 0, 1000, 20);
        service.accept(B, service.findInvite(B, null, 1), 1, 20);
        service.promote(A, B);
        int id = service.of(A).id;
        service.deposit(id, 1234);
        service.setHome(A, new Guild.Home("world", 1.5, 64, -3.5, 90, 10));
        service.describe(A, "We guard the bridge");
        service.ally(A, service.of(C), 0, 100);
        service.ally(C, service.of(A), 1, 100);
        service.toggleOpen(A);

        GuildService reloaded = new GuildService();
        reloaded.load(store.loadAll());
        Guild guild = reloaded.of(B);
        assertNotNull(guild);
        assertEquals("Knights", guild.name);
        assertEquals("KN", guild.tag);
        assertEquals(GuildRole.OFFICER, guild.role(B));
        assertEquals(GuildRole.OWNER, guild.role(A));
        assertEquals(1234, guild.bank);
        assertEquals(new Guild.Home("world", 1.5, 64, -3.5, 90, 10), guild.home);
        assertEquals("We guard the bridge", guild.description);
        assertTrue(guild.open);
        assertTrue(guild.friendlyFire);
        assertTrue(reloaded.allied(A, C));
        assertEquals(Set.of(reloaded.of(C).id), guild.allies);

        // new guilds continue after the highest id
        assertEquals(GuildService.Result.OK, reloaded.create(D, "Archers", "AR", 7, false));
        assertTrue(reloaded.of(D).id > reloaded.of(C).id);

        service.kick(A, B);
        service.disband(service.of(C).id);
        GuildService again = new GuildService();
        again.load(store.loadAll());
        assertNull(again.of(B));
        assertNull(again.of(C));
        assertTrue(again.of(A).allies.isEmpty());
    }
}
