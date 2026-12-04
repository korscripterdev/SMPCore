package team.korscripterdev.smpcore.feature.combat;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The visible edge of safe zones for players in combat. Only the client sees these blocks: they are drawn on empty
 * blocks of the zone's side faces near the player, red closest, then orange, then yellow, and nothing further away.
 * Whether the player may walk in is decided separately by the movement check, so the wall never traps anyone.
 */
final class EscapeWall {

    record BlockPos(int x, int y, int z) {
    }

    private final CombatModule module;
    private final Map<UUID, Map<BlockPos, Material>> shown = new ConcurrentHashMap<>();

    EscapeWall(CombatModule module) {
        this.module = module;
    }

    /**
     * Which colour a wall block gets for its horizontal distance from the player: 0 is the first (closest) colour,
     * -1 means transparent. The radius is split evenly between the colours.
     */
    static int shade(double distance, int radius, int colours) {
        if (distance > radius || colours <= 0) {
            return -1;
        }
        int index = (int) Math.floor(distance / ((double) radius / colours));
        return Math.min(index, colours - 1);
    }

    void update() {
        CombatSettings settings = module.settings();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!settings.wallEnabled() || !settings.zonesEnabled() || !module.service().inCombat(player.getUniqueId())) {
                clear(player);
                continue;
            }
            draw(player, settings);
        }
    }

    private void draw(Player player, CombatSettings settings) {
        Location at = player.getLocation();
        World world = at.getWorld();
        Map<BlockPos, Material> wanted = new HashMap<>();
        int radius = settings.wallRadius();
        int px = at.getBlockX();
        int py = at.getBlockY();
        int pz = at.getBlockZ();
        List<Material> colours = settings.wallMaterials().stream().filter(Material::isBlock).toList();
        if (colours.isEmpty()) {
            return;
        }
        for (CombatZone zone : module.service().zones()) {
            if (!zone.world().equals(world.getName()) || zone.contains(at)
                    || zone.distance(at.getX(), at.getZ()) > settings.wallDistance()) {
                continue;
            }
            for (int x = px - radius; x <= px + radius; x++) {
                for (int z = pz - radius; z <= pz + radius; z++) {
                    for (int y = py - settings.wallHeight(); y <= py + settings.wallHeight() + 1; y++) {
                        if (!zone.onSide(x, y, z)) {
                            continue;
                        }
                        double dx = x + 0.5 - at.getX();
                        double dz = z + 0.5 - at.getZ();
                        int shade = shade(Math.sqrt(dx * dx + dz * dz), radius, colours.size());
                        if (shade < 0 || !world.getBlockAt(x, y, z).getType().isAir()) {
                            continue;
                        }
                        wanted.put(new BlockPos(x, y, z), colours.get(shade));
                    }
                }
            }
        }
        Map<BlockPos, Material> current = shown.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
        Iterator<Map.Entry<BlockPos, Material>> iterator = current.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, Material> entry = iterator.next();
            if (!wanted.containsKey(entry.getKey())) {
                restore(player, world, entry.getKey());
                iterator.remove();
            }
        }
        for (Map.Entry<BlockPos, Material> entry : wanted.entrySet()) {
            if (current.get(entry.getKey()) != entry.getValue()) {
                BlockPos pos = entry.getKey();
                player.sendBlockChange(new Location(world, pos.x(), pos.y(), pos.z()), entry.getValue().createBlockData());
                current.put(pos, entry.getValue());
            }
        }
        if (current.isEmpty()) {
            shown.remove(player.getUniqueId());
        }
    }

    /** Shows the real blocks again wherever this player sees wall blocks. */
    void clear(Player player) {
        Map<BlockPos, Material> current = shown.remove(player.getUniqueId());
        if (current == null) {
            return;
        }
        World world = player.getWorld();
        for (BlockPos pos : current.keySet()) {
            restore(player, world, pos);
        }
    }

    void forget(UUID uuid) {
        shown.remove(uuid);
    }

    void clearAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            clear(player);
        }
        shown.clear();
    }

    private static void restore(Player player, World world, BlockPos pos) {
        Location location = new Location(world, pos.x(), pos.y(), pos.z());
        BlockData real = world.getBlockAt(location).getBlockData();
        player.sendBlockChange(location, real);
    }
}
