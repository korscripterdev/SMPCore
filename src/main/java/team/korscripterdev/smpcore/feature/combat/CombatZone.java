package team.korscripterdev.smpcore.feature.combat;

import org.bukkit.Location;

import java.util.Locale;

/**
 * A safe zone: a box of blocks, both corners included. Players cannot fight inside, and players in combat
 * cannot walk in.
 */
record CombatZone(String name, String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    static CombatZone of(String name, String world, int x1, int y1, int z1, int x2, int y2, int z2) {
        return new CombatZone(name, world, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    String key() {
        return name.toLowerCase(Locale.ROOT);
    }

    boolean contains(String worldName, double x, double y, double z) {
        return world.equals(worldName)
                && x >= minX && x < maxX + 1 && y >= minY && y < maxY + 1 && z >= minZ && z < maxZ + 1;
    }

    boolean contains(Location location) {
        return location.getWorld() != null && contains(location.getWorld().getName(), location.getX(), location.getY(), location.getZ());
    }

    /** True for blocks on the four side faces of the box. */
    boolean onSide(int x, int y, int z) {
        if (y < minY || y > maxY) {
            return false;
        }
        boolean insideX = x >= minX && x <= maxX;
        boolean insideZ = z >= minZ && z <= maxZ;
        return insideX && insideZ && (x == minX || x == maxX || z == minZ || z == maxZ);
    }

    /** Horizontal distance from a point outside the box to the box; 0 inside. */
    double distance(double x, double z) {
        double dx = Math.max(Math.max(minX - x, 0), x - (maxX + 1));
        double dz = Math.max(Math.max(minZ - z, 0), z - (maxZ + 1));
        return Math.sqrt(dx * dx + dz * dz);
    }

    long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }
}
