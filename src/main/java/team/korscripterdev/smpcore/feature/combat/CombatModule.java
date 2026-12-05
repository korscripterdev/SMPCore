package team.korscripterdev.smpcore.feature.combat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.combat.CombatStatus;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;

/**
 * Combat tagging with command rules, logout punishment, movement restrictions, safe zones with a visible escape
 * wall, and a personal PvP switch. Provides the {@link CombatStatus} API.
 */
public final class CombatModule implements SmpModule, Listener {

    public static final String ID = "combat";
    static final String P = "smpcore.combat.";

    private final SMPCore core;
    private final CombatService service;
    private final EscapeWall wall;
    private final CombatCommands commands;
    private volatile CombatStore store;
    private volatile CombatSettings settings;

    public CombatModule(SMPCore core) {
        this.core = core;
        this.service = new CombatService(core, this);
        this.wall = new EscapeWall(this);
        this.commands = new CombatCommands(core, this);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return CombatStore.MIGRATIONS;
    }

    CombatSettings settings() {
        return settings;
    }

    CombatService service() {
        return service;
    }

    CombatStore store() {
        return store;
    }

    EscapeWall wall() {
        return wall;
    }

    @Override
    public void declare(Declarations d) {
        CombatCommands c = commands;
        Suggester online = call -> call.size() <= 1 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
        Suggester zoneNames = call -> call.size() <= 1 ? service.zones().stream().map(CombatZone::name).toList() : List.of();
        d.command("combat", "ct").feature("status").permission(P + "use").playerOnly().handler(c::status);
        d.command("pvp", "pvpt").feature("pvp-toggle").permission(P + "pvp").playerOnly().handler(c::togglePvp);
        d.command("combatadmin", "cta").feature("admin").permission(P + "admin").usage("<tag|untag|list|stats>").router(new SubcommandRouter()
                .route("tag", List.of("t"), P + "admin", "{player}", c::tag, online)
                .route("untag", List.of("ut"), P + "admin", "{player}", c::untag, online)
                .route("list", List.of("ls"), P + "admin", "", c::list)
                .route("stats", List.of("st"), P + "admin", "[{player}]", c::stats, online));
        d.command("combatzone", "cz").feature("zones").permission(P + "zones").usage("<pos1|pos2|create|delete|list>").router(new SubcommandRouter()
                .route("pos1", List.of("p1"), P + "zones", "", call -> c.pos(call, 0))
                .route("pos2", List.of("p2"), P + "zones", "", call -> c.pos(call, 1))
                .route("create", List.of("c"), P + "zones", "{zone}", c::create, zoneNames)
                .route("delete", List.of("del"), P + "zones", "{zone}", c::delete, zoneNames)
                .route("list", List.of("ls"), P + "zones", "", c::zones));

        d.feature("tag").setting("tag").unitTested();
        d.feature("tag-projectiles").setting("tag");
        d.feature("tag-potions-tnt").setting("tag");
        d.feature("tag-mobs").setting("tag.on-mob-damage");
        d.feature("tag-duration").setting("tag.duration");
        d.feature("untag-on-death");
        d.feature("status").permission(P + "use").command("combat");
        d.feature("actionbar").setting("display.actionbar");
        d.feature("bossbar").setting("display.bossbar");
        d.feature("messages").setting("display.messages");
        d.feature("command-blacklist").setting("commands.mode").unitTested();
        d.feature("command-whitelist").setting("commands.mode").unitTested();
        d.feature("command-block-all").setting("commands.mode").unitTested();
        d.feature("command-allow-all").setting("commands.mode").unitTested();
        d.feature("command-permission").permission(CommandPolicy.PERMISSION_PREFIX + "<command>").setting("commands.mode").unitTested();
        d.feature("command-custom").setting("commands.custom").unitTested();
        d.feature("command-aliases").setting("commands.list").unitTested();
        d.feature("logout-kill").setting("logout.action");
        d.feature("logout-broadcast").setting("logout.broadcast");
        d.feature("logout-kick-exempt").setting("logout.ignore-kicks");
        d.feature("block-flight").setting("restrictions.flight");
        d.feature("block-elytra").setting("restrictions.elytra");
        d.feature("block-ender-pearls").setting("restrictions.ender-pearls");
        d.feature("block-chorus-fruit").setting("restrictions.chorus-fruit");
        d.feature("block-teleports").setting("restrictions.teleports");
        d.feature("world-disable").setting("disabled-worlds");
        d.feature("creative-exempt").setting("tag.ignore-creative");
        d.feature("zones").permission(P + "zones").command("combatzone").unitTested();
        d.feature("zone-no-pvp").setting("safe-zones.block-pvp");
        d.feature("zone-entry-block").setting("safe-zones.block-entry-in-combat");
        d.feature("escape-wall").setting("safe-zones.wall").unitTested();
        d.feature("escape-wall-gradient").setting("safe-zones.wall.materials").unitTested();
        d.feature("pvp-toggle").permission(P + "pvp").command("pvp").setting("pvp-toggle");
        d.feature("pvp-toggle-cooldown").setting("pvp-toggle.cooldown");
        d.feature("admin").permission(P + "admin").command("combatadmin");
        d.feature("stats").permission(P + "admin").command("combatadmin");
        d.feature("bypass").permission(P + "bypass.tag");
        d.feature("api").integration("api:CombatStatus");

        d.permission(P + "use", PermissionDefault.TRUE, "status");
        d.permission(P + "pvp", PermissionDefault.TRUE, "pvp-toggle");
        d.permission(P + "admin", PermissionDefault.OP, "admin");
        d.permission(P + "zones", PermissionDefault.OP, "zones");
        d.permission(P + "bypass.tag", PermissionDefault.FALSE, "bypass");
        d.permission(P + "bypass.commands", PermissionDefault.OP, "bypass");
        d.permission(P + "bypass.logout", PermissionDefault.FALSE, "bypass");
        d.permission(P + "bypass.zone", PermissionDefault.OP, "bypass");
        d.permission(P + "bypass.teleport", PermissionDefault.OP, "bypass");
        d.permission(P + "bypass.flight", PermissionDefault.OP, "bypass");
        d.permission(P + "bypass.pvp-cooldown", PermissionDefault.OP, "pvp-toggle-cooldown");
        d.feature("placeholder-tagged").integration("PlaceholderAPI");
        d.feature("placeholder-tag-seconds").integration("PlaceholderAPI");
        d.feature("placeholder-opponent").integration("PlaceholderAPI");
        d.feature("placeholder-pvp").integration("PlaceholderAPI");
        d.feature("placeholder-pvp-cooldown").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        settings = CombatSettings.read(context.settings());
        store = new CombatStore(core.database());
        service.loadZones();
        for (Player player : Bukkit.getOnlinePlayers()) {
            service.loadPvp(player.getUniqueId());
        }
        context.listen(new CombatListener(core, this));
        context.listen(this);
        context.timer(service::tick, 20L, 20L);
        scheduleWall(context);
        context.provide(CombatStatus.class, service);
        context.onClose(() -> {
            wall.clearAll();
            service.clearAll();
        });
    }

    private void scheduleWall(ModuleContext context) {
        context.timer(wall::update, settings.wallUpdateTicks(), settings.wallUpdateTicks());
    }

    @Override
    public void reload(ModuleContext context) {
        settings = CombatSettings.read(context.settings());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        commands.forget(event.getPlayer().getUniqueId());
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        context.onClose(r.register(ID, "combat_tagged", "placeholder-tagged", (p, a) -> r.yesNo(p, service.inCombat(p.getUniqueId()))));
        context.onClose(r.register(ID, "combat_tag_seconds", "placeholder-tag-seconds",
                (p, a) -> String.valueOf(service.remainingSeconds(p.getUniqueId()))));
        context.onClose(r.register(ID, "combat_opponent", "placeholder-opponent",
                (p, a) -> service.tag(p.getUniqueId()).map(t -> core.players().nameOf(t.opponent())).orElse("")));
        context.onClose(r.register(ID, "combat_pvp", "placeholder-pvp", (p, a) -> r.yesNo(p, service.pvpEnabled(p.getUniqueId()))));
        context.onClose(r.register(ID, "combat_pvp_cooldown", "placeholder-pvp-cooldown",
                (p, a) -> String.valueOf(service.pvpCooldownSeconds(p.getUniqueId()))));
    }
}
