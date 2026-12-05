package team.korscripterdev.smpcore.feature.teleport;

import net.kyori.adventure.text.Component;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.teleport.Teleports;
import team.korscripterdev.smpcore.command.CommandHandler;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;

/**
 * Teleport requests, spawn, warps, /back and random teleport, all sharing one warmup, cooldown, cost and
 * safety pipeline that other modules use through {@link Teleports}.
 */
public final class TeleportModule implements SmpModule {

    public static final String ID = "teleport";
    private static final String T = TpaCommands.P;
    private static final String TP = PointCommands.P;

    private final SMPCore core;
    private final TpaCommands tpaCommands;
    private final PointCommands pointCommands;
    private volatile TeleportStore store;
    private volatile TeleportService teleports;
    private volatile TpaService tpa;

    public TeleportModule(SMPCore core) {
        this.core = core;
        this.tpaCommands = new TpaCommands(core, this);
        this.pointCommands = new PointCommands(core, this);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return TeleportStore.MIGRATIONS;
    }

    TeleportStore store() {
        return store;
    }

    TeleportService teleports() {
        return teleports;
    }

    TpaService tpa() {
        return tpa;
    }

    private Suggester online() {
        return call -> call.size() <= 1 ? core.players().names().stream()
                .filter(name -> org.bukkit.Bukkit.getPlayerExact(name) != null).toList() : List.of();
    }

    private Suggester known() {
        return call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of();
    }

    private void tpaCommand(Declarations d, String name, String shortName, String feature, String permission,
                            String usage, CommandHandler handler, Suggester suggester) {
        d.command(name, shortName).feature(feature).permission(permission).playerOnly().usage(usage).handler(handler).suggest(suggester);
        d.feature(feature).permission(permission).command(name);
    }

    @Override
    public void declare(Declarations d) {
        TpaCommands c = tpaCommands;
        tpaCommand(d, "teleportrequest", "tpa", "tpa-request", T + "request", "{player}", c::request, online());
        tpaCommand(d, "teleportrequesthere", "tpahere", "tpa-request-here", T + "request.here", "{player}", c::requestHere, online());
        tpaCommand(d, "teleportaccept", "tpaccept", "tpa-accept", T + "accept", "[{player}]", c::accept, online());
        tpaCommand(d, "teleportdeny", "tpdeny", "tpa-deny", T + "accept", "[{player}]", c::deny, online());
        tpaCommand(d, "teleportcancel", "tpcancel", "tpa-cancel", T + "request", "[{player}]", c::cancel, online());
        tpaCommand(d, "teleportacceptall", "tpacceptall", "tpa-accept-all", T + "accept", "", c::acceptAll, Suggester.NONE);
        tpaCommand(d, "teleportdenyall", "tpdenyall", "tpa-deny-all", T + "accept", "", c::denyAll, Suggester.NONE);
        tpaCommand(d, "teleportcancelall", "tpcancelall", "tpa-cancel-all", T + "request", "", c::cancelAll, Suggester.NONE);
        tpaCommand(d, "teleporttoggle", "tpatoggle", "tpa-toggle", T + "toggle", "", c::toggle, Suggester.NONE);
        tpaCommand(d, "teleportautoaccept", "tpauto", "tpa-auto-accept", T + "auto", "[off|friends|allowed|all]", c::autoAccept,
                call -> List.of("off", "friends", "allowed", "all"));
        tpaCommand(d, "teleportblock", "tpblock", "tpa-block", T + "block", "{player}", c::block, known());
        tpaCommand(d, "teleportunblock", "tpunblock", "tpa-unblock", T + "block", "{player}", c::unblock, known());
        tpaCommand(d, "teleportblocklist", "tpblacklist", "tpa-block-list", T + "block", "[{page}]", c::blockList, Suggester.NONE);
        tpaCommand(d, "teleportallowlist", "tpwhitelist", "tpa-allow-list", T + "allow", "[list|add|remove] [{player}]", c::allowList,
                call -> call.size() <= 1 ? List.of("list", "add", "remove") : List.copyOf(core.players().names()));
        tpaCommand(d, "teleportrequests", "tprequests", "tpa-requests-gui", T + "accept", "", c::requestsGui, Suggester.NONE);
        tpaCommand(d, "teleportincoming", "tpincoming", "tpa-incoming", T + "accept", "", c::incoming, Suggester.NONE);
        tpaCommand(d, "teleportoutgoing", "tpoutgoing", "tpa-outgoing", T + "request", "", c::outgoing, Suggester.NONE);
        tpaCommand(d, "teleporthistory", "tphistory", "tpa-history", T + "history", "[{page}]", c::history, Suggester.NONE);
        tpaCommand(d, "teleportstatus", "tpstatus", "tpa-status", T + "request", "", c::status, Suggester.NONE);
        tpaCommand(d, "teleportsettings", "tpsettings", "tpa-settings", T + "toggle", "", c::settingsDialog, Suggester.NONE);
        tpaCommand(d, "teleportnotifications", "tpnotifications", "tpa-notifications", T + "toggle", "", c::notifications, Suggester.NONE);
        tpaCommand(d, "teleportsound", "tpsound", "tpa-sound", T + "toggle", "", c::sound, Suggester.NONE);
        tpaCommand(d, "teleporttimeout", "tptimeout", "tpa-timeout", T + "info", "", c::timeout, Suggester.NONE);
        tpaCommand(d, "teleportcooldown", "tpcooldown", "tpa-cooldown", T + "info", "", c::cooldowns, Suggester.NONE);
        tpaCommand(d, "teleportwarmup", "tpwarmup", "tpa-warmup", T + "info", "", c::warmup, Suggester.NONE);
        tpaCommand(d, "teleportcost", "tpcost", "tpa-cost", T + "info", "", c::costs, Suggester.NONE);
        tpaCommand(d, "teleportlimits", "tplimits", "tpa-limits", T + "info", "", c::limits, Suggester.NONE);
        tpaCommand(d, "teleportsafety", "tpsafety", "tpa-safety", T + "info", "", c::safety, Suggester.NONE);
        tpaCommand(d, "teleportreset", "tpreset", "tpa-reset", T + "toggle", "", c::reset, Suggester.NONE);
        tpaCommand(d, "teleportstats", "tpstats", "tpa-stats", T + "history", "", c::stats, Suggester.NONE);
        tpaCommand(d, "teleportgui", "tpgui", "tpa-gui", T + "request", "", c::gui, Suggester.NONE);
        tpaCommand(d, "teleporthelp", "tphelp", "tpa-help", T + "info", "", c::help, Suggester.NONE);
        tpaCommand(d, "teleportfriends", "tpfriends", "tpa-friends", T + "request", "", c::friendsGui, Suggester.NONE);
        tpaCommand(d, "teleporthere", "tphere", "tpa-force-here", T + "admin.here", "{player}", c::forceHere, online());
        tpaCommand(d, "teleportto", "tpto", "tpa-force-to", T + "admin.to", "{player}", c::forceTo, online());
        tpaCommand(d, "teleportaudit", "tpaudit", "tpa-audit", T + "admin.audit", "{player} [{page}]", c::audit, known());
        tpaCommand(d, "teleportdebug", "tpdebug", "tpa-debug", T + "admin.debug", "", c::debug, Suggester.NONE);
        tpaCommand(d, "teleportadmin", "tpadmin", "tpa-admin", T + "admin.manage", "[reset] {player}", c::admin,
                call -> call.size() <= 1 ? java.util.stream.Stream.concat(java.util.stream.Stream.of("reset"),
                        core.players().names().stream()).toList() : List.copyOf(core.players().names()));
        d.feature("tpa-expiry").setting("requests.timeout");
        d.feature("tpa-clickable").command("teleportrequest");
        d.feature("tpa-follow-target").command("teleportaccept");
        d.feature("tpa-bypass-toggle").permission(T + "bypass.toggle").command("teleportrequest");

        PointCommands p = pointCommands;
        d.command("spawn", "sp").feature("spawn").permission(TP + "spawn").playerOnly().usage("[{player}]").handler(p::spawn).suggest(online());
        d.command("setspawn", "ssp").feature("spawn-set").permission(TP + "spawn.set").playerOnly().handler(p::setSpawn);
        d.command("warp", "wp").feature("warp").permission(TP + "warp").playerOnly().usage("[{warp}]").handler(p::warp)
                .suggest(call -> call.size() <= 1 && call.sender() instanceof org.bukkit.entity.Player player ? p.warpNames(player) : List.of());
        d.command("setwarp", "swp").feature("warp-set").permission(TP + "warp.set").playerOnly().usage("{warp} [icon]").handler(p::setWarp);
        d.command("delwarp", "dwp").feature("warp-delete").permission(TP + "warp.delete").usage("{warp}").handler(p::deleteWarp)
                .suggest(call -> p.warpNames(null));
        d.command("warps", "wps").feature("warp-list").permission(TP + "warp").handler(p::listWarps);
        d.command("back", "bk").feature("back").permission(TP + "back").playerOnly().handler(p::back);
        d.command("deathback", "dback").feature("death-back").permission(TP + "back.death").playerOnly().handler(p::deathBack);
        d.command("randomteleport", "rtp").feature("rtp").permission(TP + "rtp").playerOnly().handler(p::randomTeleport);

        d.feature("spawn").permission(TP + "spawn").command("spawn");
        d.feature("spawn-others").permission(TP + "spawn.others").command("spawn");
        d.feature("spawn-set").permission(TP + "spawn.set").command("setspawn");
        d.feature("warp").permission(TP + "warp").command("warp");
        d.feature("warp-permissions").permission(TP + "warp.all").command("warp");
        d.feature("warp-set").permission(TP + "warp.set").command("setwarp");
        d.feature("warp-icons").permission(TP + "warp.set").command("setwarp").gui("chest:warps");
        d.feature("warp-delete").permission(TP + "warp.delete").command("delwarp");
        d.feature("warp-list").permission(TP + "warp").command("warps").gui("chest:warps");
        d.feature("back").permission(TP + "back").command("back");
        d.feature("death-back").permission(TP + "back.death").command("deathback").setting("back.save-death-location");
        d.feature("rtp").permission(TP + "rtp").command("randomteleport").setting("rtp.max-radius");
        d.feature("warmup").setting("warmup.time");
        d.feature("warmup-cancel-move").setting("warmup.cancel-on-move");
        d.feature("warmup-cancel-damage").setting("warmup.cancel-on-damage");
        d.feature("cooldowns").setting("cooldowns");
        d.feature("costs").setting("costs").integration("economy");
        d.feature("cost-refund").setting("costs");
        d.feature("safe-landing").setting("safety.enabled");
        d.feature("combat-block").setting("combat.block-teleports").integration("combat");
        d.feature("world-block").setting("disabled-worlds");
        d.feature("history").setting("history.limit");
        d.feature("bypass").permission(TeleportService.BYPASS + "*");
        d.feature("api").integration("team.korscripterdev.smpcore.api.teleport.Teleports");
        d.feature("menu-entry").gui("dialog:menu");

        for (String node : List.of("request", "request.here", "accept", "toggle", "auto", "block", "allow", "history", "info")) {
            d.permission(T + node, PermissionDefault.TRUE, "tpa-request");
        }
        for (String node : List.of("admin.here", "admin.to", "admin.audit", "admin.debug", "admin.manage", "bypass.toggle")) {
            d.permission(T + node, PermissionDefault.OP, "tpa-admin");
        }
        for (String node : List.of("spawn", "warp", "back")) {
            d.permission(TP + node, PermissionDefault.TRUE, node);
        }
        d.permission(TP + "rtp", PermissionDefault.TRUE, "rtp");
        d.permission(TP + "back.death", PermissionDefault.TRUE, "death-back");
        d.permission(TP + "warp.all", PermissionDefault.TRUE, "warp-permissions");
        d.permission(TP + "spawn.others", PermissionDefault.OP, "spawn-others");
        d.permission(TP + "spawn.set", PermissionDefault.OP, "spawn-set");
        d.permission(TP + "warp.set", PermissionDefault.OP, "warp-set");
        d.permission(TP + "warp.delete", PermissionDefault.OP, "warp-delete");
        for (String bypass : List.of("cooldown", "warmup", "cost", "combat", "world")) {
            d.permission(TeleportService.BYPASS + bypass, PermissionDefault.OP, "bypass");
        }
        d.feature("placeholder-requests-in").integration("PlaceholderAPI");
        d.feature("placeholder-requests-out").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        TeleportSettings settings = TeleportSettings.read(context.settings());
        store = new TeleportStore(core.database());
        teleports = new TeleportService(core, store, settings);
        tpa = new TpaService(core, store, settings);
        context.listen(teleports);
        context.listen(tpa);
        context.provide(Teleports.class, teleports);
        tpa.loadOnline();
        pointCommands.load();
        context.timer(() -> tpa.expire(tpaCommands::expired), 20L, 20L);
        core.mainMenu().add(new MainMenu.Entry("teleport", MainMenu.Section.PLAYER, 200, ID + ".menu-entry", T + "request",
                p -> core.messages().render(p, "tpa.menu"), p -> Component.empty(), tpaCommands::openRequests));
        core.mainMenu().add(new MainMenu.Entry("warps", MainMenu.Section.PLAYER, 210, ID + ".warp-list", TP + "warp",
                p -> core.messages().render(p, "teleport.menu-warps"), p -> Component.empty(), pointCommands::openWarps));
        core.mainMenu().add(new MainMenu.Entry("teleport-settings", MainMenu.Section.PLAYER, 220, ID + ".tpa-settings", T + "toggle",
                p -> core.messages().render(p, "tpa.settings-title"), p -> Component.empty(), tpaCommands::openSettings));
        context.onClose(() -> {
            core.mainMenu().remove("teleport");
            core.mainMenu().remove("warps");
            core.mainMenu().remove("teleport-settings");
        });
    }

    @Override
    public void reload(ModuleContext context) {
        TeleportSettings settings = TeleportSettings.read(context.settings());
        teleports.settings(settings);
        tpa.settings(settings);
    }

    @Override
    public void disable(ModuleContext context) {
        if (teleports != null) {
            teleports.shutdown();
        }
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        context.onClose(r.register(ID, "teleport_requests_in", "placeholder-requests-in",
                (p, a) -> String.valueOf(tpa.incoming(p.getUniqueId()).size())));
        context.onClose(r.register(ID, "teleport_requests_out", "placeholder-requests-out",
                (p, a) -> String.valueOf(tpa.outgoing(p.getUniqueId()).size())));
    }
}
