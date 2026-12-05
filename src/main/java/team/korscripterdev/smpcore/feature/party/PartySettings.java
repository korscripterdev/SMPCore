package team.korscripterdev.smpcore.feature.party;

import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;

record PartySettings(int defaultSize, Duration inviteExpiry, Duration offlineGrace, boolean friendlyFire,
                     boolean membersMayInvite, boolean autoCreate, boolean rejoinSummary) {

    static PartySettings read(SettingsReader r) {
        return new PartySettings(
                r.integer("default-size", 8, 2, 1000),
                r.duration("invite-expiry", Duration.ofMinutes(1), Duration.ofSeconds(10), Duration.ofHours(1)),
                r.duration("offline-grace", Duration.ofMinutes(5), Duration.ZERO, Duration.ofDays(7)),
                r.bool("friendly-fire", false),
                r.bool("members-may-invite", false),
                r.bool("auto-create", true),
                r.bool("rejoin-summary", true));
    }
}
