package team.korscripterdev.smpcore.feature.guild;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One guild. Changed only through {@link GuildService}, under its lock; collections are replaced, never changed in
 * place, so readers on other threads always see a consistent copy.
 */
final class Guild {

    record Member(UUID uuid, GuildRole role, long joined) {
    }

    /** A home position without Bukkit types, so the service stays testable. */
    record Home(String world, double x, double y, double z, float yaw, float pitch) {
    }

    final int id;
    final long created;
    volatile String name;
    volatile String tag;
    volatile String description = "";
    volatile Map<UUID, Member> members = Map.of();
    volatile Set<Integer> allies = Set.of();
    volatile Home home;
    volatile long bank;
    volatile boolean open;
    volatile boolean friendlyFire;

    Guild(int id, String name, String tag, long created) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.created = created;
    }

    static String key(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    UUID owner() {
        return members.values().stream().filter(m -> m.role() == GuildRole.OWNER).map(Member::uuid).findFirst().orElse(null);
    }

    GuildRole role(UUID player) {
        Member member = members.get(player);
        return member == null ? null : member.role();
    }

    int size() {
        return members.size();
    }

    /** Owner first, then officers, then members, each by the time they joined. */
    List<Member> ordered() {
        List<Member> list = new ArrayList<>(members.values());
        list.sort(Comparator.comparing((Member m) -> -m.role().ordinal()).thenComparingLong(Member::joined));
        return list;
    }

    void put(Member member) {
        Map<UUID, Member> copy = new LinkedHashMap<>(members);
        copy.put(member.uuid(), member);
        members = Map.copyOf(copy);
    }

    void remove(UUID player) {
        Map<UUID, Member> copy = new LinkedHashMap<>(members);
        copy.remove(player);
        members = Map.copyOf(copy);
    }
}
