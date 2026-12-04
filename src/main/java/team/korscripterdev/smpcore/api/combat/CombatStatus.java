package team.korscripterdev.smpcore.api.combat;

import java.util.UUID;

/**
 * Provided by the combat module while it is enabled.
 */
public interface CombatStatus {

    boolean inCombat(UUID player);

    /** Seconds of combat left, 0 when not in combat. */
    long remainingSeconds(UUID player);
}
