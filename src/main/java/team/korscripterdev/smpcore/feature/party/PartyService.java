package team.korscripterdev.smpcore.feature.party;

import team.korscripterdev.smpcore.api.social.Parties;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Parties in memory. Changes are synchronized; reads go through immutable member lists, so placeholders and the
 * {@link Parties} API can answer from any thread. Holds no Bukkit objects, which keeps it unit testable.
 */
final class PartyService implements Parties {

    enum Result { OK, ALREADY_IN_PARTY, TARGET_IN_PARTY, NOT_IN_PARTY, NOT_LEADER, FULL, ALREADY_INVITED, NO_INVITE, NOT_MEMBER, SELF, CLOSED }

    static final class Party {
        final long created;
        volatile UUID leader;
        /** Join order, never modified in place. */
        volatile List<UUID> members;
        final Map<UUID, Long> joined = new ConcurrentHashMap<>();
        volatile boolean open;
        volatile boolean friendlyFire;

        Party(UUID leader, long now, boolean friendlyFire) {
            this.created = now;
            this.leader = leader;
            this.members = List.of(leader);
            this.joined.put(leader, now);
            this.friendlyFire = friendlyFire;
        }

        boolean contains(UUID player) {
            return members.contains(player);
        }

        int size() {
            return members.size();
        }
    }

    record Invite(Party party, UUID inviter, long expiresAt) {
    }

    /** What leaving did: the party left behind, its new leader if the leader left, and whether it is gone. */
    record Leave(UUID player, Party party, UUID newLeader, boolean disbanded) {
    }

    private final Map<UUID, Party> byMember = new ConcurrentHashMap<>();
    private final Map<UUID, List<Invite>> invites = new ConcurrentHashMap<>();
    private final Map<UUID, Long> offlineSince = new ConcurrentHashMap<>();

    Party of(UUID player) {
        return byMember.get(player);
    }

    Collection<Party> parties() {
        return Set.copyOf(byMember.values());
    }

    /** Null when the player is already in a party. */
    synchronized Party create(UUID leader, long now, boolean friendlyFire) {
        if (byMember.containsKey(leader)) {
            return null;
        }
        Party party = new Party(leader, now, friendlyFire);
        byMember.put(leader, party);
        invites.remove(leader);
        return party;
    }

    synchronized Result invite(UUID inviter, UUID target, long now, long expiresAt, int limit, boolean membersMayInvite) {
        Party party = byMember.get(inviter);
        if (party == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!membersMayInvite && !party.leader.equals(inviter)) {
            return Result.NOT_LEADER;
        }
        if (inviter.equals(target)) {
            return Result.SELF;
        }
        if (byMember.containsKey(target)) {
            return party.contains(target) ? Result.ALREADY_IN_PARTY : Result.TARGET_IN_PARTY;
        }
        if (party.size() >= limit) {
            return Result.FULL;
        }
        List<Invite> list = new ArrayList<>(invites.getOrDefault(target, List.of()));
        list.removeIf(invite -> invite.expiresAt() <= now || !alive(invite.party()));
        if (list.stream().anyMatch(invite -> invite.party() == party)) {
            invites.put(target, List.copyOf(list));
            return Result.ALREADY_INVITED;
        }
        list.add(new Invite(party, inviter, expiresAt));
        invites.put(target, List.copyOf(list));
        return Result.OK;
    }

    private boolean alive(Party party) {
        return byMember.get(party.leader) == party;
    }

    /** Open invitations of a player, newest last, without expired ones. */
    List<Invite> invitesOf(UUID target, long now) {
        return invites.getOrDefault(target, List.of()).stream()
                .filter(invite -> invite.expiresAt() > now && alive(invite.party())).toList();
    }

    /**
     * The invitation that {@code from} names: one they sent, or one to the party they are in. With {@code from} null
     * the newest invitation.
     */
    Invite findInvite(UUID target, UUID from, long now) {
        List<Invite> list = invitesOf(target, now);
        if (from == null) {
            return list.isEmpty() ? null : list.getLast();
        }
        for (Invite invite : list.reversed()) {
            if (invite.inviter().equals(from) || invite.party().contains(from)) {
                return invite;
            }
        }
        return null;
    }

    synchronized Result accept(UUID target, Invite invite, long now, int limit) {
        if (invite == null || invite.expiresAt() <= now || !alive(invite.party())) {
            return Result.NO_INVITE;
        }
        if (byMember.containsKey(target)) {
            return Result.ALREADY_IN_PARTY;
        }
        if (invite.party().size() >= limit) {
            return Result.FULL;
        }
        add(invite.party(), target, now);
        return Result.OK;
    }

    synchronized boolean deny(UUID target, Invite invite) {
        List<Invite> list = invites.get(target);
        if (invite == null || list == null || !list.contains(invite)) {
            return false;
        }
        List<Invite> rest = new ArrayList<>(list);
        rest.remove(invite);
        if (rest.isEmpty()) {
            invites.remove(target);
        } else {
            invites.put(target, List.copyOf(rest));
        }
        return true;
    }

    /** Joins the open party that {@code member} is in. */
    synchronized Result join(UUID player, UUID member, long now, int limit) {
        Party party = byMember.get(member);
        if (party == null) {
            return Result.NOT_IN_PARTY;
        }
        if (byMember.containsKey(player)) {
            return Result.ALREADY_IN_PARTY;
        }
        if (!party.open && findInvite(player, member, now) == null) {
            return Result.CLOSED;
        }
        if (party.size() >= limit) {
            return Result.FULL;
        }
        add(party, player, now);
        return Result.OK;
    }

    private void add(Party party, UUID player, long now) {
        List<UUID> members = new ArrayList<>(party.members);
        members.add(player);
        party.members = List.copyOf(members);
        party.joined.put(player, now);
        byMember.put(player, party);
        invites.remove(player);
    }

    /** Null when the player is not in a party. A leaving leader hands over to the longest member who is online. */
    synchronized Leave leave(UUID player, Predicate<UUID> online) {
        Party party = byMember.remove(player);
        if (party == null) {
            return null;
        }
        offlineSince.remove(player);
        List<UUID> members = new ArrayList<>(party.members);
        members.remove(player);
        party.members = List.copyOf(members);
        party.joined.remove(player);
        if (members.isEmpty()) {
            return new Leave(player, party, null, true);
        }
        UUID newLeader = null;
        if (party.leader.equals(player)) {
            newLeader = members.stream().filter(online).findFirst().orElse(members.getFirst());
            party.leader = newLeader;
            promoteToFront(party, newLeader);
        }
        return new Leave(player, party, newLeader, false);
    }

    synchronized Result kick(UUID leader, UUID target) {
        Party party = byMember.get(leader);
        if (party == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!party.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (leader.equals(target)) {
            return Result.SELF;
        }
        if (!party.contains(target)) {
            return Result.NOT_MEMBER;
        }
        leave(target, id -> true);
        return Result.OK;
    }

    synchronized Result transfer(UUID leader, UUID target) {
        Party party = byMember.get(leader);
        if (party == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!party.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (leader.equals(target)) {
            return Result.SELF;
        }
        if (!party.contains(target)) {
            return Result.NOT_MEMBER;
        }
        party.leader = target;
        promoteToFront(party, target);
        return Result.OK;
    }

    private static void promoteToFront(Party party, UUID leader) {
        List<UUID> members = new ArrayList<>(party.members);
        members.remove(leader);
        members.addFirst(leader);
        party.members = List.copyOf(members);
    }

    /** Removes everyone; returns the members it had, or null when the player is in no party. */
    synchronized List<UUID> disband(UUID member) {
        Party party = byMember.get(member);
        if (party == null) {
            return null;
        }
        List<UUID> members = party.members;
        for (UUID id : members) {
            byMember.remove(id);
            offlineSince.remove(id);
        }
        party.members = List.of();
        party.joined.clear();
        return members;
    }

    void wentOffline(UUID player, long now) {
        if (byMember.containsKey(player)) {
            offlineSince.put(player, now);
        }
    }

    void cameOnline(UUID player) {
        offlineSince.remove(player);
    }

    /** Takes out members who have been offline longer than the grace time. */
    synchronized List<Leave> removeOffline(long now, long graceMillis, Predicate<UUID> online) {
        List<Leave> left = new ArrayList<>();
        for (Map.Entry<UUID, Long> entry : Set.copyOf(offlineSince.entrySet())) {
            if (now - entry.getValue() >= graceMillis && !online.test(entry.getKey())) {
                Leave leave = leave(entry.getKey(), online);
                if (leave != null) {
                    left.add(leave);
                }
            }
        }
        return left;
    }

    /** Drops expired invitations so the map does not grow with players who never answer. */
    synchronized void pruneInvites(long now) {
        for (UUID target : new HashSet<>(invites.keySet())) {
            List<Invite> live = invitesOf(target, now);
            if (live.isEmpty()) {
                invites.remove(target);
            } else {
                invites.put(target, live);
            }
        }
    }

    synchronized void clear() {
        byMember.clear();
        invites.clear();
        offlineSince.clear();
    }

    @Override
    public boolean sameParty(UUID a, UUID b) {
        Party party = byMember.get(a);
        return party != null && party == byMember.get(b);
    }

    @Override
    public List<UUID> partyMembers(UUID player) {
        Party party = byMember.get(player);
        return party == null ? List.of() : party.members;
    }

    @Override
    public Optional<UUID> partyLeader(UUID player) {
        Party party = byMember.get(player);
        return party == null ? Optional.empty() : Optional.of(party.leader);
    }
}
