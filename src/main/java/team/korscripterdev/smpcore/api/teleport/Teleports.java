package team.korscripterdev.smpcore.api.teleport;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

/**
 * Shared teleport handling: warmup, cancellation on movement, cooldowns, safe landing spots, /back and costs.
 * Other modules (homes, friends, guilds) should teleport through this so the same rules apply everywhere.
 */
public interface Teleports {

    /**
     * Starts a teleport. The future completes with {@code true} once the player arrived, or {@code false} when it
     * was refused or cancelled; the player is told why.
     *
     * @param category cooldown and cost group such as "home", "warp" or "tpa"
     */
    CompletableFuture<Boolean> teleport(Player player, Location target, String category);

    boolean hasPending(Player player);

    void cancel(Player player);
}
