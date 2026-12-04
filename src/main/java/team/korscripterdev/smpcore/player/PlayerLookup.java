package team.korscripterdev.smpcore.player;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Name and UUID lookup for players who have joined at least once, without blocking on Mojang lookups.
 */
public interface PlayerLookup {

    Optional<KnownPlayer> byName(String name);

    Optional<KnownPlayer> byId(UUID uuid);

    Collection<String> names();

    default String nameOf(UUID uuid) {
        return byId(uuid).map(KnownPlayer::name).orElse(uuid.toString().substring(0, 8));
    }
}
