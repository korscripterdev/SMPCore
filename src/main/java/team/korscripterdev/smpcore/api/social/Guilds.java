package team.korscripterdev.smpcore.api.social;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Provided by the guild module while it is enabled. Guilds are kept in memory, so every answer is immediate and
 * safe from any thread.
 */
public interface Guilds {

    Optional<String> guildName(UUID player);

    Optional<String> guildTag(UUID player);

    /** Members of the player's guild, the owner first; empty when not in a guild. */
    List<UUID> guildMembers(UUID player);

    boolean sameGuild(UUID a, UUID b);

    /** Whether the two players are in different guilds that are allied. */
    boolean allied(UUID a, UUID b);
}
