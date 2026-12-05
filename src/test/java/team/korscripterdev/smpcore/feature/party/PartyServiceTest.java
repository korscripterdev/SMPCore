package team.korscripterdev.smpcore.feature.party;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyServiceTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();
    private static final UUID D = UUID.randomUUID();

    private static PartyService partyOf(UUID leader, UUID... members) {
        PartyService service = new PartyService();
        service.create(leader, 0, false);
        for (UUID member : members) {
            assertEquals(PartyService.Result.OK, service.invite(leader, member, 0, 1000, 8, false));
            assertEquals(PartyService.Result.OK, service.accept(member, service.findInvite(member, leader, 1), 1, 8));
        }
        return service;
    }

    @Test
    void invitationsJoinTheParty() {
        PartyService service = partyOf(A, B);
        assertTrue(service.sameParty(A, B));
        assertEquals(List.of(A, B), service.partyMembers(B));
        assertEquals(A, service.partyLeader(B).orElseThrow());
        assertNull(service.create(B, 2, false));

        assertEquals(PartyService.Result.NOT_LEADER, service.invite(B, C, 2, 1000, 8, false));
        assertEquals(PartyService.Result.OK, service.invite(B, C, 2, 1000, 8, true));
        assertEquals(PartyService.Result.ALREADY_INVITED, service.invite(A, C, 2, 1000, 8, false));
        assertEquals(PartyService.Result.SELF, service.invite(A, A, 2, 1000, 8, false));
        assertEquals(PartyService.Result.ALREADY_IN_PARTY, service.invite(A, B, 2, 1000, 8, false));
        assertEquals(PartyService.Result.NOT_IN_PARTY, service.invite(D, C, 2, 1000, 8, false));
        // the invitation can be accepted naming anyone in the party
        assertNotNull(service.findInvite(C, A, 3));
    }

    @Test
    void expiredAndDeniedInvitationsCannotBeAccepted() {
        PartyService service = partyOf(A);
        service.invite(A, B, 0, 100, 8, false);
        assertNull(service.findInvite(B, A, 100));
        PartyService.Invite stale = service.invitesOf(B, 50).getFirst();
        assertEquals(PartyService.Result.NO_INVITE, service.accept(B, stale, 100, 8));

        service.invite(A, C, 200, 1000, 8, false);
        PartyService.Invite invite = service.findInvite(C, null, 201);
        assertTrue(service.deny(C, invite));
        assertFalse(service.deny(C, invite));
        assertNull(service.findInvite(C, null, 202));

        service.pruneInvites(2000);
        assertTrue(service.invitesOf(B, 0).isEmpty());
    }

    @Test
    void sizeLimitIsKept() {
        PartyService service = partyOf(A, B);
        assertEquals(PartyService.Result.FULL, service.invite(A, C, 0, 1000, 2, false));
        service.invite(A, C, 0, 1000, 3, false);
        service.invite(A, D, 0, 1000, 3, false);
        assertEquals(PartyService.Result.OK, service.accept(C, service.findInvite(C, A, 1), 1, 3));
        assertEquals(PartyService.Result.FULL, service.accept(D, service.findInvite(D, A, 1), 1, 3));
    }

    @Test
    void openPartiesCanBeJoinedWithoutInvitation() {
        PartyService service = partyOf(A, B);
        assertEquals(PartyService.Result.CLOSED, service.join(C, B, 0, 8));
        service.of(A).open = true;
        assertEquals(PartyService.Result.OK, service.join(C, B, 0, 8));
        assertEquals(PartyService.Result.ALREADY_IN_PARTY, service.join(C, A, 0, 8));
        assertEquals(PartyService.Result.NOT_IN_PARTY, service.join(D, UUID.randomUUID(), 0, 8));
    }

    @Test
    void leaderLeavingHandsOverToTheLongestMemberOnline() {
        PartyService service = partyOf(A, B, C);
        PartyService.Leave leave = service.leave(A, Set.of(C)::contains);
        assertEquals(C, leave.newLeader());
        assertFalse(leave.disbanded());
        assertEquals(List.of(C, B), service.partyMembers(B));

        PartyService.Leave member = service.leave(B, id -> true);
        assertNull(member.newLeader());
        PartyService.Leave last = service.leave(C, id -> true);
        assertTrue(last.disbanded());
        assertNull(service.of(C));
        assertNull(service.leave(C, id -> true));
    }

    @Test
    void leaderCanKickTransferAndDisband() {
        PartyService service = partyOf(A, B, C);
        assertEquals(PartyService.Result.NOT_LEADER, service.kick(B, C));
        assertEquals(PartyService.Result.SELF, service.kick(A, A));
        assertEquals(PartyService.Result.NOT_MEMBER, service.kick(A, D));
        assertEquals(PartyService.Result.OK, service.kick(A, C));
        assertNull(service.of(C));

        assertEquals(PartyService.Result.OK, service.transfer(A, B));
        assertEquals(B, service.partyLeader(A).orElseThrow());
        assertEquals(List.of(B, A), service.partyMembers(A));
        assertEquals(PartyService.Result.NOT_LEADER, service.transfer(A, B));

        PartyService.Party party = service.of(A);
        assertEquals(List.of(B, A), service.disband(A));
        assertNull(service.of(A));
        assertNull(service.of(B));
        assertTrue(party.members.isEmpty());
        assertNull(service.disband(A));
    }

    @Test
    void membersOfflinePastTheGraceTimeLeave() {
        PartyService service = partyOf(A, B, C);
        service.wentOffline(A, 1000);
        service.wentOffline(B, 1000);
        service.cameOnline(B);
        Set<UUID> online = Set.of(B, C);
        assertTrue(service.removeOffline(1500, 1000, online::contains).isEmpty());
        List<PartyService.Leave> left = service.removeOffline(2000, 1000, online::contains);
        assertEquals(1, left.size());
        assertEquals(A, left.getFirst().player());
        assertEquals(B, left.getFirst().newLeader());
        assertSame(service.of(B), service.of(C));
        assertNull(service.of(A));
    }

    @Test
    void shippedSettingsAreValid() throws InvalidConfigurationException {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resources.resolve("modules/party/config.yml").toFile());
        SettingsReader reader = new SettingsReader(yaml, "modules/party/config.yml");
        PartySettings settings = PartySettings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals(8, settings.defaultSize());
        assertEquals(Duration.ofMinutes(5), settings.offlineGrace());
        assertFalse(settings.friendlyFire());

        YamlConfiguration bad = new YamlConfiguration();
        bad.loadFromString("default-size: 1\n");
        SettingsReader badReader = new SettingsReader(bad, "test");
        PartySettings.read(badReader);
        assertEquals(1, badReader.problems().size());
    }
}
