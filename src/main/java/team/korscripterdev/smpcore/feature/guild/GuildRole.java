package team.korscripterdev.smpcore.feature.guild;

import java.util.Locale;

/** Ranks in a guild, lowest first. */
enum GuildRole {
    MEMBER, OFFICER, OWNER;

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    boolean above(GuildRole other) {
        return ordinal() > other.ordinal();
    }

    static GuildRole parse(String text) {
        for (GuildRole role : values()) {
            if (role.id().equalsIgnoreCase(text)) {
                return role;
            }
        }
        return null;
    }
}
