package team.korscripterdev.smpcore.player;

import java.util.UUID;

public record KnownPlayer(UUID uuid, String name, long firstJoin, long lastSeen) {
}
