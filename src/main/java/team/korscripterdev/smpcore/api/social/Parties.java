package team.korscripterdev.smpcore.api.social;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Provided by the party module while it is enabled. Parties live in memory, so every answer is immediate and safe
 * from any thread.
 */
public interface Parties {

    boolean sameParty(UUID a, UUID b);

    /** Members of the player's party in the order they joined, the leader first; empty when not in a party. */
    List<UUID> partyMembers(UUID player);

    Optional<UUID> partyLeader(UUID player);
}
