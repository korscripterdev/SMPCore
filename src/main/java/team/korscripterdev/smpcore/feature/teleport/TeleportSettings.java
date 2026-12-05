package team.korscripterdev.smpcore.feature.teleport;

import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record TeleportSettings(
        Duration warmup,
        boolean cancelOnMove,
        boolean cancelOnDamage,
        boolean safeLanding,
        int safeSearchRadius,
        boolean blockInCombat,
        Map<String, Duration> cooldowns,
        Map<String, String> costs,
        boolean backOnDeath,
        Set<String> backIgnoredWorlds,
        Duration requestTimeout,
        int maxOutgoing,
        int maxIncoming,
        boolean requestSound,
        String defaultAutoAccept,
        int rtpMinRadius,
        int rtpMaxRadius,
        int rtpAttempts,
        Set<String> rtpWorlds,
        Set<String> disabledWorlds,
        int historyLimit) {

    static final List<String> CATEGORIES = List.of("tpa", "home", "warp", "spawn", "back", "rtp", "friend", "party", "guild");

    static TeleportSettings read(SettingsReader r) {
        Map<String, Duration> cooldowns = new HashMap<>();
        Map<String, String> costs = new HashMap<>();
        for (String category : CATEGORIES) {
            cooldowns.put(category, r.duration("cooldowns." + category, category.equals("rtp") ? Duration.ofMinutes(5) : Duration.ZERO,
                    Duration.ZERO, Duration.ofDays(7)));
            costs.put(category, r.string("costs." + category, "0"));
        }
        return new TeleportSettings(
                r.duration("warmup.time", Duration.ofSeconds(3), Duration.ZERO, Duration.ofMinutes(1)),
                r.bool("warmup.cancel-on-move", true),
                r.bool("warmup.cancel-on-damage", true),
                r.bool("safety.enabled", true),
                r.integer("safety.search-radius", 4, 0, 16),
                r.bool("combat.block-teleports", true),
                Map.copyOf(cooldowns),
                Map.copyOf(costs),
                r.bool("back.save-death-location", true),
                Set.copyOf(r.strings("back.ignored-worlds", List.of())),
                r.duration("requests.timeout", Duration.ofSeconds(60), Duration.ofSeconds(10), Duration.ofMinutes(30)),
                r.integer("requests.max-outgoing", 3, 1, 50),
                r.integer("requests.max-incoming", 10, 1, 100),
                r.bool("requests.sound", true),
                r.string("requests.default-auto-accept", "off"),
                r.integer("rtp.min-radius", 500, 0, 1_000_000),
                r.integer("rtp.max-radius", 5000, 16, 10_000_000),
                r.integer("rtp.attempts", 12, 1, 50),
                Set.copyOf(r.strings("rtp.worlds", List.of())),
                Set.copyOf(r.strings("disabled-worlds", List.of())),
                r.integer("history.limit", 100, 0, 10_000));
    }
}
