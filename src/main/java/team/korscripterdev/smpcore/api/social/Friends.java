package team.korscripterdev.smpcore.api.social;

import java.util.Set;
import java.util.UUID;

/**
 * Provided by the friends module while it is enabled. Answers from an in-memory cache, safe on the main thread.
 */
public interface Friends {

    boolean areFriends(UUID a, UUID b);

    Set<UUID> friendsOf(UUID player);
}
