package team.korscripterdev.smpcore.feature.combat;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record CombatSettings(
        Duration duration,
        boolean tagAttacker,
        boolean tagVictim,
        boolean tagOnMobDamage,
        boolean ignoreCreative,
        boolean actionBar,
        boolean bossBar,
        boolean chatMessages,
        CommandPolicy commands,
        boolean killOnLogout,
        boolean broadcastLogout,
        boolean ignoreKicks,
        boolean blockFlight,
        boolean blockElytra,
        boolean blockEnderPearls,
        boolean blockChorusFruit,
        boolean blockTeleports,
        Set<String> disabledWorlds,
        boolean zonesEnabled,
        boolean zonesBlockPvp,
        boolean zonesBlockEntry,
        boolean wallEnabled,
        int wallRadius,
        int wallHeight,
        int wallDistance,
        List<Material> wallMaterials,
        int wallUpdateTicks,
        boolean pvpToggle,
        boolean pvpDefault,
        Duration pvpToggleCooldown) {

    static CombatSettings read(SettingsReader r) {
        Map<String, Boolean> rules = new HashMap<>();
        ConfigurationSection section = r.section() == null ? null : r.section().getConfigurationSection("commands.custom.rules");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String value = String.valueOf(section.get(key));
                switch (value.toLowerCase(java.util.Locale.ROOT)) {
                    case "allow", "true" -> rules.put(key, true);
                    case "deny", "false" -> rules.put(key, false);
                    default -> r.problems().add("commands.custom.rules." + key + ": use allow or deny");
                }
            }
        }
        CommandPolicy policy = new CommandPolicy(
                r.enumValue("commands.mode", CommandPolicy.Mode.class, CommandPolicy.Mode.BLACKLIST),
                r.strings("commands.list", List.of()),
                rules,
                !"deny".equalsIgnoreCase(r.string("commands.custom.default", "allow")));
        List<Material> materials = new java.util.ArrayList<>();
        for (String name : r.strings("safe-zones.wall.materials",
                List.of("RED_STAINED_GLASS", "ORANGE_STAINED_GLASS", "YELLOW_STAINED_GLASS"))) {
            // Only the name is checked here; EscapeWall skips anything that is not a block when drawing.
            Material material = Material.matchMaterial(name.trim().toUpperCase(java.util.Locale.ROOT));
            if (material == null) {
                r.problems().add("safe-zones.wall.materials: unknown material '" + name + "'");
            } else {
                materials.add(material);
            }
        }
        if (materials.isEmpty()) {
            materials = List.of(Material.RED_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS);
        }
        return new CombatSettings(
                r.duration("tag.duration", Duration.ofSeconds(15), Duration.ofSeconds(1), Duration.ofMinutes(10)),
                r.bool("tag.attacker", true),
                r.bool("tag.victim", true),
                r.bool("tag.on-mob-damage", false),
                r.bool("tag.ignore-creative", true),
                r.bool("display.actionbar", true),
                r.bool("display.bossbar", true),
                r.bool("display.messages", true),
                policy,
                "KILL".equalsIgnoreCase(r.string("logout.action", "KILL")),
                r.bool("logout.broadcast", true),
                r.bool("logout.ignore-kicks", true),
                r.bool("restrictions.flight", true),
                r.bool("restrictions.elytra", false),
                r.bool("restrictions.ender-pearls", false),
                r.bool("restrictions.chorus-fruit", false),
                r.bool("restrictions.teleports", true),
                Set.copyOf(r.strings("disabled-worlds", List.of())),
                r.bool("safe-zones.enabled", true),
                r.bool("safe-zones.block-pvp", true),
                r.bool("safe-zones.block-entry-in-combat", true),
                r.bool("safe-zones.wall.enabled", true),
                r.integer("safe-zones.wall.radius", 6, 1, 16),
                r.integer("safe-zones.wall.height", 3, 1, 8),
                r.integer("safe-zones.wall.show-distance", 8, 1, 32),
                List.copyOf(materials),
                r.integer("safe-zones.wall.update-ticks", 5, 1, 40),
                r.bool("pvp-toggle.enabled", true),
                r.bool("pvp-toggle.default", true),
                r.duration("pvp-toggle.cooldown", Duration.ofSeconds(60), Duration.ZERO, Duration.ofDays(1)));
    }
}
