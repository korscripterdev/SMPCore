package team.korscripterdev.smpcore.feature.guild;

import java.util.Locale;

/** What a role may do in its guild. The owner may do everything. */
enum GuildAction {
    INVITE, KICK, PROMOTE, SET_HOME, WITHDRAW, DESCRIPTION, ALLY, SETTINGS;

    String id() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static GuildAction parse(String text) {
        for (GuildAction action : values()) {
            if (action.id().equalsIgnoreCase(text.trim())) {
                return action;
            }
        }
        return null;
    }
}
