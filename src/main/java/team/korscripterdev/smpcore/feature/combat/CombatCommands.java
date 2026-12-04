package team.korscripterdev.smpcore.feature.combat;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.player.KnownPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

final class CombatCommands {

    private static final Pattern ZONE_NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");

    private final SMPCore core;
    private final CombatModule module;
    private final CombatService service;
    private final Map<UUID, Location[]> selections = new ConcurrentHashMap<>();

    CombatCommands(SMPCore core, CombatModule module) {
        this.core = core;
        this.module = module;
        this.service = module.service();
    }

    void status(CommandCall call) throws CommandFailure {
        Player player = call.player();
        long seconds = service.remainingSeconds(player.getUniqueId());
        call.reply(seconds > 0 ? "combat.status-tagged" : "combat.status-free", Placeholder.unparsed("seconds", String.valueOf(seconds)));
        if (module.settings().pvpToggle()) {
            call.reply(service.pvpEnabled(player.getUniqueId()) ? "combat.status-pvp-on" : "combat.status-pvp-off");
        }
        CombatZone zone = service.zoneAt(player.getLocation());
        if (zone != null) {
            call.reply("combat.status-zone", Placeholder.unparsed("zone", zone.name()));
        }
    }

    void togglePvp(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (!module.settings().pvpToggle()) {
            throw new CommandFailure("combat.pvp-toggle-disabled");
        }
        if (service.inCombat(player.getUniqueId())) {
            throw new CommandFailure("combat.pvp-in-combat");
        }
        long wait = service.pvpCooldownSeconds(player.getUniqueId());
        if (wait > 0 && !call.has(CombatModule.P + "bypass.pvp-cooldown")) {
            throw new CommandFailure("combat.pvp-cooldown", Placeholder.unparsed("seconds", String.valueOf(wait)));
        }
        boolean enabled = !service.pvpEnabled(player.getUniqueId());
        service.setPvp(player.getUniqueId(), enabled);
        call.reply(enabled ? "combat.pvp-on" : "combat.pvp-off");
    }

    // admin

    void tag(CommandCall call) throws CommandFailure {
        Player target = call.online(0);
        if (!service.tag(target, null)) {
            throw new CommandFailure("combat.exempt", Placeholder.unparsed("player", target.getName()));
        }
        core.audit().log(LogCategory.COMBAT, call.sender().getName(), "tag", target.getName());
        call.reply("combat.admin-tagged", Placeholder.unparsed("player", target.getName()));
    }

    void untag(CommandCall call) throws CommandFailure {
        Player target = call.online(0);
        if (!service.inCombat(target.getUniqueId())) {
            throw new CommandFailure("combat.not-tagged", Placeholder.unparsed("player", target.getName()));
        }
        service.untag(target, true);
        core.audit().log(LogCategory.COMBAT, call.sender().getName(), "untag", target.getName());
        call.reply("combat.admin-untagged", Placeholder.unparsed("player", target.getName()));
    }

    void list(CommandCall call) {
        var tagged = service.tagged().stream().filter(service::inCombat).toList();
        if (tagged.isEmpty()) {
            call.reply("combat.list-empty");
            return;
        }
        call.reply("combat.list-header", Placeholder.unparsed("count", String.valueOf(tagged.size())));
        for (UUID uuid : tagged) {
            Player player = Bukkit.getPlayer(uuid);
            String opponent = service.tag(uuid).map(CombatService.Tag::opponent)
                    .flatMap(o -> o == null ? java.util.Optional.empty() : core.players().byId(o)).map(KnownPlayer::name).orElse("-");
            call.reply("combat.list-line", Placeholder.unparsed("player", player == null ? uuid.toString() : player.getName()),
                    Placeholder.unparsed("seconds", String.valueOf(service.remainingSeconds(uuid))),
                    Placeholder.unparsed("opponent", opponent));
        }
    }

    void stats(CommandCall call) throws CommandFailure {
        KnownPlayer target = call.size() == 0 ? core.players().byId(call.player().getUniqueId()).orElseThrow(call::usage) : call.known(0);
        module.store().stats(target.uuid()).thenAccept(stats -> core.sync(() ->
                call.reply("combat.stats", Placeholder.unparsed("player", target.name()),
                        Placeholder.unparsed("tags", String.valueOf(stats[0])), Placeholder.unparsed("logouts", String.valueOf(stats[1])))));
    }

    // zones

    void pos(CommandCall call, int index) throws CommandFailure {
        Player player = call.player();
        Location[] selection = selections.computeIfAbsent(player.getUniqueId(), id -> new Location[2]);
        selection[index] = player.getLocation().toBlockLocation();
        call.reply("combat.zone-pos", Placeholder.unparsed("number", String.valueOf(index + 1)),
                Placeholder.unparsed("x", String.valueOf(selection[index].getBlockX())),
                Placeholder.unparsed("y", String.valueOf(selection[index].getBlockY())),
                Placeholder.unparsed("z", String.valueOf(selection[index].getBlockZ())));
    }

    void create(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        String name = call.arg(0);
        if (!ZONE_NAME.matcher(name).matches()) {
            throw new CommandFailure("combat.zone-invalid-name", Placeholder.unparsed("zone", name));
        }
        Location[] selection = selections.get(player.getUniqueId());
        if (selection == null || selection[0] == null || selection[1] == null) {
            throw new CommandFailure("combat.zone-no-selection");
        }
        if (!selection[0].getWorld().equals(selection[1].getWorld())) {
            throw new CommandFailure("combat.zone-two-worlds");
        }
        boolean existed = service.zone(name) != null;
        CombatZone zone = CombatZone.of(name, selection[0].getWorld().getName(), selection[0].getBlockX(), selection[0].getBlockY(),
                selection[0].getBlockZ(), selection[1].getBlockX(), selection[1].getBlockY(), selection[1].getBlockZ());
        service.putZone(zone);
        core.audit().log(LogCategory.COMBAT, player.getName(), existed ? "redefine safe zone" : "create safe zone", zone.name());
        call.reply(existed ? "combat.zone-updated" : "combat.zone-created", Placeholder.unparsed("zone", zone.name()),
                Placeholder.unparsed("blocks", String.valueOf(zone.volume())));
    }

    void delete(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        if (!service.removeZone(call.arg(0))) {
            throw new CommandFailure("combat.zone-unknown", Placeholder.unparsed("zone", call.arg(0)));
        }
        core.audit().log(LogCategory.COMBAT, call.sender().getName(), "delete safe zone", call.arg(0));
        call.reply("combat.zone-deleted", Placeholder.unparsed("zone", call.arg(0)));
    }

    void zones(CommandCall call) {
        var zones = service.zones();
        if (zones.isEmpty()) {
            call.reply("combat.zone-list-empty");
            return;
        }
        call.reply("combat.zone-list-header", Placeholder.unparsed("count", String.valueOf(zones.size())));
        for (CombatZone zone : zones) {
            call.reply("combat.zone-list-line", Placeholder.unparsed("zone", zone.name()), Placeholder.unparsed("world", zone.world()),
                    Placeholder.unparsed("from", zone.minX() + ", " + zone.minY() + ", " + zone.minZ()),
                    Placeholder.unparsed("to", zone.maxX() + ", " + zone.maxY() + ", " + zone.maxZ()));
        }
    }

    void forget(UUID uuid) {
        selections.remove(uuid);
    }
}
