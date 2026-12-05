package team.korscripterdev.smpcore.feature.guild;

import team.korscripterdev.smpcore.api.social.Guilds;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * All guilds in memory. Every change happens under this object's lock and is handed to {@link Persistence}, which
 * writes it to the database in order. Holds no Bukkit objects, so the rules can be unit tested.
 */
final class GuildService implements Guilds {

    enum Result {
        OK, ALREADY_IN_GUILD, TARGET_IN_GUILD, NOT_IN_GUILD, NO_PERMISSION, FULL, ALREADY_INVITED, NO_INVITE,
        NOT_MEMBER, SELF, CLOSED, NAME_TAKEN, TAG_TAKEN, NAME_INVALID, TAG_INVALID, NO_GUILD, OWNER_CANNOT_LEAVE,
        RANK_TOO_HIGH, ALREADY_ALLIED, NOT_ALLIED, ALLY_REQUESTED, ALLIED, ALLY_LIMIT, NOT_ENOUGH_MONEY, SAME_GUILD,
        TOO_LONG
    }

    /** Receives every change in the order it happened. */
    interface Persistence {
        void saveGuild(Guild guild);

        void deleteGuild(int id);

        void saveMember(int guild, Guild.Member member);

        void deleteMember(UUID player);

        void saveAlly(int a, int b);

        void deleteAlly(int a, int b);

        Persistence NONE = new Persistence() {
            @Override
            public void saveGuild(Guild guild) {
            }

            @Override
            public void deleteGuild(int id) {
            }

            @Override
            public void saveMember(int guild, Guild.Member member) {
            }

            @Override
            public void deleteMember(UUID player) {
            }

            @Override
            public void saveAlly(int a, int b) {
            }

            @Override
            public void deleteAlly(int a, int b) {
            }
        };
    }

    /** Settings that the rules depend on. */
    record Rules(Pattern name, Pattern tag, int maxDescription, int maxAllies, Map<GuildRole, Set<GuildAction>> permissions) {

        static final Rules DEFAULT = new Rules(Pattern.compile("[\\p{L}\\p{N}_ ]{3,24}"), Pattern.compile("[\\p{L}\\p{N}]{2,6}"),
                120, 5, defaultPermissions());

        static Map<GuildRole, Set<GuildAction>> defaultPermissions() {
            Map<GuildRole, Set<GuildAction>> map = new EnumMap<>(GuildRole.class);
            map.put(GuildRole.OWNER, EnumSet.allOf(GuildAction.class));
            map.put(GuildRole.OFFICER, EnumSet.of(GuildAction.INVITE, GuildAction.KICK, GuildAction.SET_HOME, GuildAction.DESCRIPTION));
            map.put(GuildRole.MEMBER, EnumSet.noneOf(GuildAction.class));
            return map;
        }

        boolean allows(GuildRole role, GuildAction action) {
            return role == GuildRole.OWNER || permissions.getOrDefault(role, Set.of()).contains(action);
        }
    }

    record Invite(int guild, UUID inviter, long expiresAt) {
    }

    record Leave(UUID player, Guild guild, boolean disbanded) {
    }

    private final Map<Integer, Guild> guilds = new ConcurrentHashMap<>();
    private final Map<UUID, Guild> byMember = new ConcurrentHashMap<>();
    private final Map<UUID, List<Invite>> invites = new ConcurrentHashMap<>();
    /** requesting guild -> (asked guild -> expiry) */
    private final Map<Integer, Map<Integer, Long>> allyRequests = new ConcurrentHashMap<>();
    private volatile Persistence persistence = Persistence.NONE;
    private volatile Rules rules = Rules.DEFAULT;
    private int nextId = 1;

    void persistence(Persistence persistence) {
        this.persistence = persistence;
    }

    void rules(Rules rules) {
        this.rules = rules;
    }

    Rules rules() {
        return rules;
    }

    /** Replaces everything with what the database holds. */
    synchronized void load(Collection<Guild> loaded) {
        clear();
        for (Guild guild : loaded) {
            guilds.put(guild.id, guild);
            for (UUID member : guild.members.keySet()) {
                byMember.put(member, guild);
            }
            nextId = Math.max(nextId, guild.id + 1);
        }
    }

    synchronized void clear() {
        guilds.clear();
        byMember.clear();
        invites.clear();
        allyRequests.clear();
        nextId = 1;
    }

    // lookups

    Guild of(UUID player) {
        return byMember.get(player);
    }

    Guild byId(int id) {
        return guilds.get(id);
    }

    Guild byName(String name) {
        String key = Guild.key(name);
        for (Guild guild : guilds.values()) {
            if (Guild.key(guild.name).equals(key) || Guild.key(guild.tag).equals(key)) {
                return guild;
            }
        }
        return null;
    }

    Collection<Guild> all() {
        return List.copyOf(guilds.values());
    }

    boolean can(UUID player, GuildAction action) {
        Guild guild = byMember.get(player);
        return guild != null && rules.allows(guild.role(player), action);
    }

    private Result check(Guild guild, UUID actor, GuildAction action) {
        if (guild == null) {
            return Result.NOT_IN_GUILD;
        }
        return rules.allows(guild.role(actor), action) ? Result.OK : Result.NO_PERMISSION;
    }

    private Result validName(String name, Guild except) {
        if (name == null || !rules.name.matcher(name).matches()) {
            return Result.NAME_INVALID;
        }
        Guild other = byName(name);
        return other != null && other != except ? Result.NAME_TAKEN : Result.OK;
    }

    private Result validTag(String tag, Guild except) {
        if (tag == null || !rules.tag.matcher(tag).matches()) {
            return Result.TAG_INVALID;
        }
        Guild other = byName(tag);
        return other != null && other != except ? Result.TAG_TAKEN : Result.OK;
    }

    // creating and removing

    /** Checks a creation without doing it, so the caller can charge the price first. */
    synchronized Result canCreate(UUID owner, String name, String tag) {
        if (byMember.containsKey(owner)) {
            return Result.ALREADY_IN_GUILD;
        }
        Result result = validName(name, null);
        if (result != Result.OK) {
            return result;
        }
        return validTag(tag, null);
    }

    synchronized Result create(UUID owner, String name, String tag, long now, boolean friendlyFire) {
        Result result = canCreate(owner, name, tag);
        if (result != Result.OK) {
            return result;
        }
        Guild guild = new Guild(nextId++, name.trim(), tag.trim(), now);
        guild.friendlyFire = friendlyFire;
        Guild.Member member = new Guild.Member(owner, GuildRole.OWNER, now);
        guild.put(member);
        guilds.put(guild.id, guild);
        byMember.put(owner, guild);
        invites.remove(owner);
        persistence.saveGuild(guild);
        persistence.saveMember(guild.id, member);
        return Result.OK;
    }

    /** Removes the guild; returns its members, or null when there is no such guild. */
    synchronized List<UUID> disband(int id) {
        Guild guild = guilds.remove(id);
        if (guild == null) {
            return null;
        }
        List<UUID> members = guild.ordered().stream().map(Guild.Member::uuid).toList();
        for (UUID member : members) {
            byMember.remove(member);
        }
        for (int ally : guild.allies) {
            Guild other = guilds.get(ally);
            if (other != null) {
                other.allies = without(other.allies, id);
            }
        }
        allyRequests.remove(id);
        allyRequests.values().forEach(map -> map.remove(id));
        persistence.deleteGuild(id);
        return members;
    }

    // membership

    synchronized Result invite(UUID inviter, UUID target, long now, long expiresAt, int limit) {
        Guild guild = byMember.get(inviter);
        Result allowed = check(guild, inviter, GuildAction.INVITE);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (inviter.equals(target)) {
            return Result.SELF;
        }
        if (byMember.containsKey(target)) {
            return guild.members.containsKey(target) ? Result.ALREADY_IN_GUILD : Result.TARGET_IN_GUILD;
        }
        if (guild.size() >= limit) {
            return Result.FULL;
        }
        List<Invite> list = new ArrayList<>(invitesOf(target, now));
        if (list.stream().anyMatch(invite -> invite.guild() == guild.id)) {
            return Result.ALREADY_INVITED;
        }
        list.add(new Invite(guild.id, inviter, expiresAt));
        invites.put(target, List.copyOf(list));
        return Result.OK;
    }

    List<Invite> invitesOf(UUID target, long now) {
        return invites.getOrDefault(target, List.of()).stream()
                .filter(invite -> invite.expiresAt() > now && guilds.containsKey(invite.guild())).toList();
    }

    /** The invitation from the named guild, or the newest one when {@code guild} is null. */
    Invite findInvite(UUID target, Guild guild, long now) {
        List<Invite> list = invitesOf(target, now);
        if (guild == null) {
            return list.isEmpty() ? null : list.getLast();
        }
        return list.stream().filter(invite -> invite.guild() == guild.id).reduce((a, b) -> b).orElse(null);
    }

    synchronized Result accept(UUID target, Invite invite, long now, int limit) {
        Guild guild = invite == null ? null : guilds.get(invite.guild());
        if (guild == null || invite.expiresAt() <= now) {
            return Result.NO_INVITE;
        }
        if (byMember.containsKey(target)) {
            return Result.ALREADY_IN_GUILD;
        }
        if (guild.size() >= limit) {
            return Result.FULL;
        }
        add(guild, target, now);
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

    synchronized Result join(UUID player, Guild guild, long now, int limit) {
        if (guild == null || !guilds.containsKey(guild.id)) {
            return Result.NO_GUILD;
        }
        if (byMember.containsKey(player)) {
            return Result.ALREADY_IN_GUILD;
        }
        if (!guild.open && findInvite(player, guild, now) == null) {
            return Result.CLOSED;
        }
        if (guild.size() >= limit) {
            return Result.FULL;
        }
        add(guild, player, now);
        return Result.OK;
    }

    private void add(Guild guild, UUID player, long now) {
        Guild.Member member = new Guild.Member(player, GuildRole.MEMBER, now);
        guild.put(member);
        byMember.put(player, guild);
        invites.remove(player);
        persistence.saveMember(guild.id, member);
    }

    /** An owner can only leave a guild they are alone in, which disbands it. */
    synchronized Leave leave(UUID player) {
        Guild guild = byMember.get(player);
        if (guild == null) {
            return null;
        }
        if (guild.role(player) == GuildRole.OWNER) {
            if (guild.size() > 1) {
                return new Leave(player, guild, false);
            }
            disband(guild.id);
            return new Leave(player, guild, true);
        }
        guild.remove(player);
        byMember.remove(player);
        persistence.deleteMember(player);
        return new Leave(player, guild, false);
    }

    synchronized Result kick(UUID actor, UUID target) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.KICK);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (actor.equals(target)) {
            return Result.SELF;
        }
        GuildRole role = guild.role(target);
        if (role == null) {
            return Result.NOT_MEMBER;
        }
        if (!guild.role(actor).above(role)) {
            return Result.RANK_TOO_HIGH;
        }
        guild.remove(target);
        byMember.remove(target);
        persistence.deleteMember(target);
        return Result.OK;
    }

    /** Raises a member one rank; never to the actor's own rank or to owner. */
    synchronized Result promote(UUID actor, UUID target) {
        return changeRank(actor, target, 1);
    }

    synchronized Result demote(UUID actor, UUID target) {
        return changeRank(actor, target, -1);
    }

    private Result changeRank(UUID actor, UUID target, int step) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.PROMOTE);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (actor.equals(target)) {
            return Result.SELF;
        }
        Guild.Member member = guild.members.get(target);
        if (member == null) {
            return Result.NOT_MEMBER;
        }
        GuildRole own = guild.role(actor);
        int next = member.role().ordinal() + step;
        if (!own.above(member.role()) || next < 0 || next >= own.ordinal()) {
            return Result.RANK_TOO_HIGH;
        }
        Guild.Member changed = new Guild.Member(target, GuildRole.values()[next], member.joined());
        guild.put(changed);
        persistence.saveMember(guild.id, changed);
        return Result.OK;
    }

    synchronized Result transfer(UUID owner, UUID target) {
        Guild guild = byMember.get(owner);
        if (guild == null) {
            return Result.NOT_IN_GUILD;
        }
        if (guild.role(owner) != GuildRole.OWNER) {
            return Result.NO_PERMISSION;
        }
        if (owner.equals(target)) {
            return Result.SELF;
        }
        Guild.Member member = guild.members.get(target);
        if (member == null) {
            return Result.NOT_MEMBER;
        }
        Guild.Member newOwner = new Guild.Member(target, GuildRole.OWNER, member.joined());
        Guild.Member oldOwner = new Guild.Member(owner, GuildRole.OFFICER, guild.members.get(owner).joined());
        guild.put(newOwner);
        guild.put(oldOwner);
        persistence.saveMember(guild.id, newOwner);
        persistence.saveMember(guild.id, oldOwner);
        return Result.OK;
    }

    // guild settings

    synchronized Result setHome(UUID actor, Guild.Home home) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.SET_HOME);
        if (allowed == Result.OK) {
            guild.home = home;
            persistence.saveGuild(guild);
        }
        return allowed;
    }

    synchronized Result describe(UUID actor, String text) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.DESCRIPTION);
        if (allowed != Result.OK) {
            return allowed;
        }
        String value = text == null ? "" : text.strip();
        if (value.length() > rules.maxDescription()) {
            return Result.TOO_LONG;
        }
        guild.description = value;
        persistence.saveGuild(guild);
        return Result.OK;
    }

    synchronized Result rename(UUID actor, String name) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.SETTINGS);
        if (allowed != Result.OK) {
            return allowed;
        }
        Result valid = validName(name, guild);
        if (valid != Result.OK) {
            return valid;
        }
        guild.name = name.trim();
        persistence.saveGuild(guild);
        return Result.OK;
    }

    synchronized Result retag(UUID actor, String tag) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.SETTINGS);
        if (allowed != Result.OK) {
            return allowed;
        }
        Result valid = validTag(tag, guild);
        if (valid != Result.OK) {
            return valid;
        }
        guild.tag = tag.trim();
        persistence.saveGuild(guild);
        return Result.OK;
    }

    synchronized Result toggleOpen(UUID actor) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.SETTINGS);
        if (allowed == Result.OK) {
            guild.open = !guild.open;
            persistence.saveGuild(guild);
        }
        return allowed;
    }

    synchronized Result toggleFriendlyFire(UUID actor) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.SETTINGS);
        if (allowed == Result.OK) {
            guild.friendlyFire = !guild.friendlyFire;
            persistence.saveGuild(guild);
        }
        return allowed;
    }

    // bank

    synchronized Result deposit(int id, long amount) {
        Guild guild = guilds.get(id);
        if (guild == null) {
            return Result.NO_GUILD;
        }
        if (amount <= 0 || Long.MAX_VALUE - guild.bank < amount) {
            return Result.NOT_ENOUGH_MONEY;
        }
        guild.bank += amount;
        persistence.saveGuild(guild);
        return Result.OK;
    }

    synchronized Result withdraw(UUID actor, long amount) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.WITHDRAW);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (amount <= 0 || guild.bank < amount) {
            return Result.NOT_ENOUGH_MONEY;
        }
        guild.bank -= amount;
        persistence.saveGuild(guild);
        return Result.OK;
    }

    // alliances

    /** Asks for an alliance, or forms it when the other guild already asked. */
    synchronized Result ally(UUID actor, Guild other, long now, long expiresAt) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.ALLY);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (other == null || !guilds.containsKey(other.id)) {
            return Result.NO_GUILD;
        }
        if (other == guild) {
            return Result.SAME_GUILD;
        }
        if (guild.allies.contains(other.id)) {
            return Result.ALREADY_ALLIED;
        }
        if (guild.allies.size() >= rules.maxAllies() || other.allies.size() >= rules.maxAllies()) {
            return Result.ALLY_LIMIT;
        }
        Long asked = allyRequests.getOrDefault(other.id, Map.of()).get(guild.id);
        if (asked != null && asked > now) {
            allyRequests.get(other.id).remove(guild.id);
            guild.allies = with(guild.allies, other.id);
            other.allies = with(other.allies, guild.id);
            persistence.saveAlly(Math.min(guild.id, other.id), Math.max(guild.id, other.id));
            return Result.ALLIED;
        }
        allyRequests.computeIfAbsent(guild.id, k -> new ConcurrentHashMap<>()).put(other.id, expiresAt);
        return Result.ALLY_REQUESTED;
    }

    synchronized Result unally(UUID actor, Guild other) {
        Guild guild = byMember.get(actor);
        Result allowed = check(guild, actor, GuildAction.ALLY);
        if (allowed != Result.OK) {
            return allowed;
        }
        if (other == null || !guild.allies.contains(other.id)) {
            return Result.NOT_ALLIED;
        }
        guild.allies = without(guild.allies, other.id);
        other.allies = without(other.allies, guild.id);
        persistence.deleteAlly(Math.min(guild.id, other.id), Math.max(guild.id, other.id));
        return Result.OK;
    }

    private static Set<Integer> with(Set<Integer> set, int id) {
        Set<Integer> copy = new HashSet<>(set);
        copy.add(id);
        return Set.copyOf(copy);
    }

    private static Set<Integer> without(Set<Integer> set, int id) {
        Set<Integer> copy = new HashSet<>(set);
        copy.remove(id);
        return Set.copyOf(copy);
    }

    synchronized void prune(long now) {
        for (UUID target : new HashSet<>(invites.keySet())) {
            List<Invite> live = invitesOf(target, now);
            if (live.isEmpty()) {
                invites.remove(target);
            } else {
                invites.put(target, live);
            }
        }
        for (Map<Integer, Long> map : allyRequests.values()) {
            map.values().removeIf(expiry -> expiry <= now);
        }
    }

    /** Guilds sorted for the ranking, best first. */
    List<Guild> ranking(boolean byBank) {
        List<Guild> list = new ArrayList<>(guilds.values());
        list.sort((a, b) -> byBank ? Long.compare(b.bank, a.bank) != 0 ? Long.compare(b.bank, a.bank) : a.name.compareToIgnoreCase(b.name)
                : b.size() != a.size() ? Integer.compare(b.size(), a.size()) : a.name.compareToIgnoreCase(b.name));
        return list;
    }

    // API

    @Override
    public Optional<String> guildName(UUID player) {
        Guild guild = byMember.get(player);
        return guild == null ? Optional.empty() : Optional.of(guild.name);
    }

    @Override
    public Optional<String> guildTag(UUID player) {
        Guild guild = byMember.get(player);
        return guild == null ? Optional.empty() : Optional.of(guild.tag);
    }

    @Override
    public List<UUID> guildMembers(UUID player) {
        Guild guild = byMember.get(player);
        return guild == null ? List.of() : guild.ordered().stream().map(Guild.Member::uuid).toList();
    }

    @Override
    public boolean sameGuild(UUID a, UUID b) {
        Guild guild = byMember.get(a);
        return guild != null && guild == byMember.get(b);
    }

    @Override
    public boolean allied(UUID a, UUID b) {
        Guild ga = byMember.get(a);
        Guild gb = byMember.get(b);
        return ga != null && gb != null && ga != gb && ga.allies.contains(gb.id);
    }
}
