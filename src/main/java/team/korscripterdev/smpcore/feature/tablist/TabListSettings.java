package team.korscripterdev.smpcore.feature.tablist;

import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * @param header       lines that replace the translated header for everyone; empty uses each player's language
 * @param footer       the same for the footer
 * @param worldGroups  worlds whose players see each other when {@code perWorld} is on; a world in no group is its own
 * @param groupWeights list weight per chat group, lower case
 */
record TabListSettings(IntegrationPolicy policy, List<String> externalPlugins, Duration interval,
                       List<String> header, List<String> footer, String nameFormat, String guildTagFormat,
                       boolean perWorld, List<Set<String>> worldGroups, boolean permissionWeights,
                       Map<String, Integer> groupWeights) {

    static final int MAX_WEIGHT = 1_000_000;

    static TabListSettings read(SettingsReader r) {
        String raw = r.string("policy", "AUTO");
        IntegrationPolicy policy = IntegrationPolicy.parse(raw).orElseGet(() -> {
            r.problems().add(r.source() + ":policy '" + raw + "' is not one of AUTO, INTERNAL, EXTERNAL, PREFER_INTERNAL, "
                    + "PREFER_EXTERNAL, DISABLED");
            return IntegrationPolicy.AUTO;
        });
        List<Set<String>> groups = new ArrayList<>();
        for (String entry : r.strings("per-world.groups", List.of("world, world_nether, world_the_end"))) {
            Set<String> group = new LinkedHashSet<>();
            for (String world : entry.split(",")) {
                if (!world.isBlank()) {
                    group.add(world.trim());
                }
            }
            if (!group.isEmpty()) {
                groups.add(Set.copyOf(group));
            }
        }
        Map<String, Integer> weights = new LinkedHashMap<>();
        ConfigurationSection section = r.section() == null ? null : r.section().getConfigurationSection("sort.groups");
        if (section != null) {
            for (String group : section.getKeys(false)) {
                weights.put(group.toLowerCase(Locale.ROOT), r.integer("sort.groups." + group, 0, 0, MAX_WEIGHT));
            }
        }
        return new TabListSettings(policy,
                List.copyOf(r.strings("external-plugins", List.of("TAB"))),
                r.duration("refresh-interval", Duration.ofSeconds(2), Duration.ofMillis(500), Duration.ofMinutes(1)),
                List.copyOf(r.strings("header", List.of())),
                List.copyOf(r.strings("footer", List.of())),
                r.string("name-format", "<prefix><player><suffix><guild_tag>"),
                r.string("guild-tag-format", " <dark_gray>[<gray><tag></gray>]"),
                r.bool("per-world.enabled", false),
                List.copyOf(groups),
                r.bool("sort.permission-weights", true),
                Map.copyOf(weights));
    }

    /**
     * Whether SMPCore fills in the player list. AUTO and PREFER_EXTERNAL step aside while another player list
     * plugin is running; INTERNAL and PREFER_INTERNAL never do; EXTERNAL and DISABLED leave the list alone.
     */
    static boolean manages(IntegrationPolicy policy, boolean externalRunning) {
        return switch (policy) {
            case INTERNAL, PREFER_INTERNAL -> true;
            case AUTO, PREFER_EXTERNAL -> !externalRunning;
            case EXTERNAL, DISABLED -> false;
        };
    }

    /** Whether players in these two worlds see each other in the list. */
    boolean sameList(String a, String b) {
        if (!perWorld || a.equals(b)) {
            return true;
        }
        for (Set<String> group : worldGroups) {
            if (group.contains(a) && group.contains(b)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The weight a player is listed with, higher first: the larger of the {@code smpcore.tablist.weight.<n>}
     * permission and the weight of their chat group. {@code permissionWeight} is -1 when they have none.
     */
    int weight(int permissionWeight, String group) {
        int weight = permissionWeights ? Math.max(0, permissionWeight) : 0;
        if (group != null && !group.isEmpty()) {
            weight = Math.max(weight, groupWeights.getOrDefault(group.toLowerCase(Locale.ROOT), 0));
        }
        return Math.min(weight, MAX_WEIGHT);
    }
}
