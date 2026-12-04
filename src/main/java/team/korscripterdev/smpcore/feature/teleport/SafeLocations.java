package team.korscripterdev.smpcore.feature.teleport;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.Set;

/**
 * Checks whether a player can stand at a location without taking damage, and searches nearby for one.
 */
final class SafeLocations {

    private static final Set<Material> DANGEROUS_GROUND = Set.of(Material.LAVA, Material.MAGMA_BLOCK, Material.CACTUS,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.SWEET_BERRY_BUSH,
            Material.POWDER_SNOW, Material.WITHER_ROSE, Material.POINTED_DRIPSTONE);

    private SafeLocations() {
    }

    static boolean isSafe(Location location) {
        World world = location.getWorld();
        if (world == null || !world.getWorldBorder().isInside(location)) {
            return false;
        }
        int y = location.getBlockY();
        if (y <= world.getMinHeight() || y >= world.getMaxHeight() - 1) {
            return false;
        }
        Block feet = location.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        Block ground = feet.getRelative(0, -1, 0);
        return passable(feet) && passable(head) && solidGround(ground);
    }

    private static boolean passable(Block block) {
        Material type = block.getType();
        return block.isPassable() && !DANGEROUS_GROUND.contains(type) && type != Material.WATER && !Tag.FIRE.isTagged(type)
                && type != Material.NETHER_PORTAL && type != Material.END_PORTAL;
    }

    private static boolean solidGround(Block block) {
        Material type = block.getType();
        return (type.isSolid() || type == Material.WATER) && !DANGEROUS_GROUND.contains(type);
    }

    /**
     * Finds a safe spot near the target: first the same column, then the surrounding columns up to the radius.
     *
     * @return the safe location (block centre, keeping yaw and pitch), or {@code null}
     */
    static Location findSafe(Location target, int radius) {
        if (isSafe(target)) {
            return target;
        }
        World world = target.getWorld();
        if (world == null) {
            return null;
        }
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int dy = 0; dy <= radius + 2; dy++) {
                        for (int sign : new int[]{1, -1}) {
                            Location candidate = target.clone().add(dx, dy * sign, dz);
                            candidate.setX(candidate.getBlockX() + 0.5);
                            candidate.setY(candidate.getBlockY());
                            candidate.setZ(candidate.getBlockZ() + 0.5);
                            if (isSafe(candidate)) {
                                return candidate;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Highest safe spot in a column, used by random teleport. */
    static Location surface(World world, int x, int z) {
        Block top = world.getHighestBlockAt(x, z);
        Location location = top.getLocation().add(0.5, 1, 0.5);
        return isSafe(location) && top.getType() != Material.WATER ? location : null;
    }
}
