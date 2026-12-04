package team.korscripterdev.smpcore.feature.friends;

import team.korscripterdev.smpcore.configuration.SettingsReader;

record FriendSettings(int defaultLimit, int maxOutgoing, boolean joinNotices, boolean loginSummary) {

    static FriendSettings read(SettingsReader r) {
        return new FriendSettings(
                r.integer("default-limit", 50, 0, 10_000),
                r.integer("max-outgoing-requests", 20, 1, 1000),
                r.bool("join-notices", true),
                r.bool("login-summary", true));
    }
}
