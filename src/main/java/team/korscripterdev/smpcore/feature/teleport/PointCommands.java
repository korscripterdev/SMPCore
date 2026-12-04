package team.korscripterdev.smpcore.feature.teleport;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Items;
import team.korscripterdev.smpcore.gui.PagedMenu;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Spawn, warps, /back, death location and random teleport.
 */
final class PointCommands {

    static final String P = "smpcore.teleport.";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final String SPAWN = "spawn";
    private static final String WARP = "warp";

    private final SMPCore core;
    private final TeleportModule module;
    private final Map<String, TeleportStore.Point> warps = new ConcurrentHashMap<>();
    private volatile TeleportStore.Point spawn;

    PointCommands(SMPCore core, TeleportModule module) {
        this.core = core;
        this.module = module;
    }

    void load() {
        module.store().points(WARP).thenAccept(points -> {
            warps.clear();
            points.forEach(point -> warps.put(point.name().toLowerCase(Locale.ROOT), point));
        });
        module.store().points(SPAWN).thenAccept(points -> spawn = points.isEmpty() ? null : points.getFirst());
    }

    Location spawnLocation(World fallbackWorld) {
        TeleportStore.Point point = spawn;
        Location location = point == null ? null : point.toLocation();
        return location != null ? location : fallbackWorld.getSpawnLocation();
    }

    void spawn(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (call.size() > 0) {
            call.require(P + "spawn.others");
            Player target = call.online(0);
            target.teleportAsync(spawnLocation(target.getWorld()));
            call.reply("teleport.spawn-other", Placeholder.unparsed("player", target.getName()));
            return;
        }
        module.teleports().teleport(player, spawnLocation(player.getWorld()), "spawn");
    }

    void setSpawn(CommandCall call) throws CommandFailure {
        Player player = call.player();
        TeleportStore.Point point = TeleportStore.Point.of(SPAWN, SPAWN, player.getLocation(), null);
        module.store().savePoint(point, player.getName());
        spawn = point;
        player.getWorld().setSpawnLocation(player.getLocation());
        core.audit().log(LogCategory.ADMINISTRATION, player.getName(), "set spawn", describe(player.getLocation()));
        call.reply("teleport.spawn-set");
    }

    void warp(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (call.size() == 0) {
            openWarps(player);
            return;
        }
        TeleportStore.Point point = warps.get(call.arg(0).toLowerCase(Locale.ROOT));
        if (point == null) {
            throw new CommandFailure("teleport.warp-unknown", Placeholder.unparsed("warp", call.arg(0)));
        }
        if (!canUse(player, point)) {
            throw new CommandFailure("command.no-permission");
        }
        Location location = point.toLocation();
        if (location == null) {
            throw new CommandFailure("teleport.world-missing", Placeholder.unparsed("world", point.world()));
        }
        module.teleports().teleport(player, location, "warp");
    }

    private boolean canUse(Player player, TeleportStore.Point point) {
        return core.permissions().has(player, P + "warp.all") || core.permissions().has(player, P + "warp." + point.name().toLowerCase(Locale.ROOT));
    }

    void setWarp(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        String name = call.arg(0);
        if (!NAME.matcher(name).matches()) {
            throw new CommandFailure("teleport.invalid-name", Placeholder.unparsed("name", name));
        }
        String icon = call.size() > 1 ? Items.material(call.arg(1), Material.ENDER_PEARL).name() : null;
        TeleportStore.Point point = TeleportStore.Point.of(WARP, name, player.getLocation(), icon);
        boolean existed = warps.containsKey(name.toLowerCase(Locale.ROOT));
        warps.put(name.toLowerCase(Locale.ROOT), point);
        module.store().savePoint(point, player.getName());
        core.audit().log(LogCategory.ADMINISTRATION, player.getName(), (existed ? "move" : "create") + " warp " + name, describe(player.getLocation()));
        call.reply(existed ? "teleport.warp-moved" : "teleport.warp-set", Placeholder.unparsed("warp", name));
    }

    void deleteWarp(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        String key = call.arg(0).toLowerCase(Locale.ROOT);
        TeleportStore.Point removed = warps.remove(key);
        if (removed == null) {
            throw new CommandFailure("teleport.warp-unknown", Placeholder.unparsed("warp", call.arg(0)));
        }
        module.store().deletePoint(WARP, removed.name());
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), "delete warp " + removed.name(), "");
        call.reply("teleport.warp-deleted", Placeholder.unparsed("warp", removed.name()));
    }

    void listWarps(CommandCall call) throws CommandFailure {
        if (call.sender() instanceof Player player) {
            openWarps(player);
            return;
        }
        call.reply("teleport.warp-list", Placeholder.unparsed("warps", String.join(", ", warpNames(null))));
    }

    List<String> warpNames(Player viewer) {
        return warps.values().stream().filter(p -> viewer == null || canUse(viewer, p)).map(TeleportStore.Point::name)
                .sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    void openWarps(Player player) {
        List<TeleportStore.Point> visible = warps.values().stream().filter(p -> canUse(player, p))
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name())).toList();
        new PagedMenu<>(core.messages(), "teleport.warps-title", visible, 6, (viewer, point) -> new PagedMenu.Entry(
                Items.icon(Items.material(point.icon(), Material.ENDER_PEARL),
                        core.messages().render(viewer, "teleport.warp-item", Placeholder.unparsed("warp", point.name())),
                        core.messages().lines(viewer, "teleport.warp-lore", Placeholder.unparsed("world", point.world()),
                                Placeholder.unparsed("x", String.valueOf((int) point.x())), Placeholder.unparsed("y", String.valueOf((int) point.y())),
                                Placeholder.unparsed("z", String.valueOf((int) point.z())))),
                (clicker, click) -> {
                    clicker.closeInventory();
                    core.commands().execute(core.commands().spec("warp"), clicker, core.commands().settings("warp").name(),
                            new String[]{point.name()});
                })).open(player, 0);
    }

    void back(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Location location = module.teleports().back(player.getUniqueId())
                .orElseThrow(() -> new CommandFailure("teleport.no-back"));
        module.teleports().teleport(player, location, "back");
    }

    void deathBack(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Location location = module.teleports().death(player.getUniqueId())
                .orElseThrow(() -> new CommandFailure("teleport.no-death"));
        module.teleports().teleport(player, location, "back");
    }

    /** Picks random columns in a ring around the world spawn, loading chunks asynchronously, until one is safe. */
    void randomTeleport(CommandCall call) throws CommandFailure {
        Player player = call.player();
        TeleportSettings s = module.teleports().settings();
        World world = player.getWorld();
        if (!s.rtpWorlds().isEmpty() && !s.rtpWorlds().contains(world.getName())) {
            throw new CommandFailure("teleport.rtp-world");
        }
        if (world.getEnvironment() != World.Environment.NORMAL && s.rtpWorlds().isEmpty()) {
            throw new CommandFailure("teleport.rtp-world");
        }
        long cooldown = module.teleports().cooldownSeconds(player.getUniqueId(), "rtp");
        if (cooldown > 0 && !core.permissions().has(player, TeleportService.BYPASS + "cooldown")) {
            throw new CommandFailure("teleport.cooldown", Placeholder.unparsed("seconds", String.valueOf(cooldown)));
        }
        call.reply("teleport.rtp-searching");
        attempt(player, world, s, s.rtpAttempts());
    }

    private void attempt(Player player, World world, TeleportSettings s, int attemptsLeft) {
        if (attemptsLeft <= 0 || !player.isOnline()) {
            core.messages().send(player, "teleport.rtp-failed");
            return;
        }
        Location center = world.getWorldBorder().getCenter();
        double maxBorder = world.getWorldBorder().getSize() / 2 - 16;
        double max = Math.min(s.rtpMaxRadius(), maxBorder);
        double min = Math.min(s.rtpMinRadius(), max - 1);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double distance = min + random.nextDouble() * Math.max(1, max - min);
        double angle = random.nextDouble() * Math.PI * 2;
        int x = (int) (center.getX() + Math.cos(angle) * distance);
        int z = (int) (center.getZ() + Math.sin(angle) * distance);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> core.sync(() -> {
            Location found = SafeLocations.surface(world, x, z);
            if (found == null) {
                attempt(player, world, s, attemptsLeft - 1);
                return;
            }
            found.setYaw(player.getLocation().getYaw());
            module.teleports().teleport(player, found, "rtp").thenAccept(success -> {
                if (success) {
                    core.sync(() -> core.messages().send(player, "teleport.rtp-done", Placeholder.unparsed("x", String.valueOf(x)),
                            Placeholder.unparsed("z", String.valueOf(z))));
                }
            });
        }));
    }

    private static String describe(Location location) {
        return location.getWorld().getName() + " " + location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ();
    }
}
