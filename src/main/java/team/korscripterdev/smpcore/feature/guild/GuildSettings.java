package team.korscripterdev.smpcore.feature.guild;

import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

record GuildSettings(GuildService.Rules rules, int defaultMembers, String createCost, Duration inviteExpiry,
                     boolean friendlyFire, boolean protectAllies, boolean joinNotices) {

    static GuildSettings read(SettingsReader r) {
        int nameMin = r.integer("name-length.min", 3, 1, 32);
        int nameMax = r.integer("name-length.max", 24, nameMin, 32);
        int tagMin = r.integer("tag-length.min", 2, 1, 16);
        int tagMax = r.integer("tag-length.max", 6, tagMin, 16);
        Pattern name = Pattern.compile("[\\p{L}\\p{N}_ ]{" + nameMin + "," + nameMax + "}");
        Pattern tag = Pattern.compile("[\\p{L}\\p{N}]{" + tagMin + "," + tagMax + "}");
        Map<GuildRole, Set<GuildAction>> permissions = new EnumMap<>(GuildRole.class);
        permissions.put(GuildRole.OWNER, EnumSet.allOf(GuildAction.class));
        for (GuildRole role : List.of(GuildRole.OFFICER, GuildRole.MEMBER)) {
            Set<GuildAction> defaults = GuildService.Rules.DEFAULT.permissions().get(role);
            List<String> raw = r.strings("roles." + role.id(), defaults.stream().map(GuildAction::id).toList());
            Set<GuildAction> actions = EnumSet.noneOf(GuildAction.class);
            for (String entry : raw) {
                GuildAction action = GuildAction.parse(entry);
                if (action == null) {
                    r.problems().add(r.source() + ":roles." + role.id() + " has unknown action '" + entry + "'");
                } else {
                    actions.add(action);
                }
            }
            permissions.put(role, actions);
        }
        GuildService.Rules rules = new GuildService.Rules(name, tag, r.integer("description-length", 120, 0, 500),
                r.integer("max-allies", 5, 0, 100), permissions);
        return new GuildSettings(rules,
                r.integer("default-members", 20, 1, 10_000),
                r.string("create-cost", "0"),
                r.duration("invite-expiry", Duration.ofMinutes(2), Duration.ofSeconds(10), Duration.ofDays(1)),
                r.bool("friendly-fire", false),
                r.bool("protect-allies", true),
                r.bool("join-notices", true));
    }
}
