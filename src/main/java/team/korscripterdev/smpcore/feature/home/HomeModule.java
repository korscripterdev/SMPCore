package team.korscripterdev.smpcore.feature.home;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.AsyncValues;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;
import java.util.UUID;

/**
 * Named homes with icons, public sharing, visit counts and per-permission limits.
 */
public final class HomeModule implements SmpModule, Listener {

    public static final String ID = "home";
    private static final String P = HomeCommands.P;

    private final SMPCore core;
    private final HomeCommands commands;
    private volatile HomeStore store;
    private volatile HomeSettings settings;

    public HomeModule(SMPCore core) {
        this.core = core;
        this.commands = new HomeCommands(core, this);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<String> dependencies() {
        return List.of("teleport");
    }

    @Override
    public List<Migration> migrations() {
        return HomeStore.MIGRATIONS;
    }

    HomeStore store() {
        return store;
    }

    HomeSettings settings() {
        return settings;
    }

    private Suggester ownHomes() {
        return call -> call.size() <= 1 && call.sender() instanceof Player player ? commands.cachedNames(player.getUniqueId()) : List.of();
    }

    @Override
    public void declare(Declarations d) {
        HomeCommands c = commands;
        d.command("home", "h").feature("teleport").permission(P + "use").playerOnly().usage("[{home}]").handler(c::home).suggest(ownHomes());
        d.command("sethome", "sh").feature("set").permission(P + "set").playerOnly().usage("[{home}]").handler(c::set).suggest(ownHomes());
        d.command("delhome", "dh").feature("delete").permission(P + "delete").playerOnly().usage("{home}").handler(c::delete).suggest(ownHomes());
        d.command("homes", "hs").feature("list").permission(P + "use").playerOnly().usage("[{player}]").handler(c::list)
                .suggest(call -> call.has(P + "admin.others") ? List.copyOf(core.players().names()) : List.of());
        d.command("renamehome", "rh").feature("rename").permission(P + "rename").playerOnly().usage("{home} {new-name}").handler(c::rename).suggest(ownHomes());
        d.command("homeicon", "hi").feature("icon").permission(P + "icon").playerOnly().usage("{home}").handler(c::icon).suggest(ownHomes());
        d.command("homepublic", "hp").feature("public").permission(P + "public").playerOnly().usage("{home}").handler(c::share).suggest(ownHomes());
        d.command("visithome", "vh").feature("visit").permission(P + "visit").playerOnly().usage("{player} {home}").handler(c::visit)
                .suggest(call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of());

        d.feature("teleport").permission(P + "use").command("home");
        d.feature("default-home").command("home").setting("default-name");
        d.feature("set").permission(P + "set").command("sethome");
        d.feature("move").permission(P + "set").command("sethome");
        d.feature("delete").permission(P + "delete").command("delhome");
        d.feature("delete-confirm").gui("dialog:home-options");
        d.feature("list").permission(P + "use").command("homes").gui("chest:homes");
        d.feature("rename").permission(P + "rename").command("renamehome").gui("dialog:home-rename");
        d.feature("icon").permission(P + "icon").command("homeicon");
        d.feature("public").permission(P + "public").command("homepublic");
        d.feature("visit").permission(P + "visit").command("visithome");
        d.feature("visit-count").gui("chest:homes");
        d.feature("limit").permission(P + "limit.<n>").setting("default-limit");
        d.feature("world-block").setting("disabled-worlds");
        d.feature("admin-others").permission(P + "admin.others").command("home");
        d.feature("options-dialog").gui("dialog:home-options");
        d.feature("menu-entry").gui("dialog:menu");

        d.permission(P + "use", PermissionDefault.TRUE, "teleport");
        d.permission(P + "set", PermissionDefault.TRUE, "set");
        d.permission(P + "delete", PermissionDefault.TRUE, "delete");
        d.permission(P + "rename", PermissionDefault.TRUE, "rename");
        d.permission(P + "icon", PermissionDefault.TRUE, "icon");
        d.permission(P + "public", PermissionDefault.TRUE, "public");
        d.permission(P + "visit", PermissionDefault.TRUE, "visit");
        d.permission(P + "admin.others", PermissionDefault.OP, "admin-others");
        d.permission(P + "bypass.world", PermissionDefault.OP, "world-block");
        d.permission(P + "limit.unlimited", PermissionDefault.OP, "limit");
        d.feature("placeholder-count").integration("PlaceholderAPI");
        d.feature("placeholder-limit").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        settings = HomeSettings.read(context.settings());
        store = new HomeStore(core.database());
        context.listen(this);
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            commands.preload(player.getUniqueId());
        }
        core.mainMenu().add(new MainMenu.Entry("homes", MainMenu.Section.PLAYER, 50, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "home.menu"), p -> Component.empty(), p -> commands.openList(p, p.getUniqueId(), 0)));
        context.onClose(() -> core.mainMenu().remove("homes"));
    }

    @Override
    public void reload(ModuleContext context) {
        settings = HomeSettings.read(context.settings());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        commands.preload(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        commands.forget(event.getPlayer().getUniqueId());
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        AsyncValues<UUID, Integer> counts = new AsyncValues<>(uuid -> store.load(uuid).thenApply(List::size), r::refreshMillis);
        context.onClose(r.register(ID, "home_count", "placeholder-count", (p, a) -> {
            Integer count = counts.get(p.getUniqueId());
            return count == null ? r.loading(p) : String.valueOf(count);
        }));
        // the limit comes from permissions, which are only known while the player is online
        context.onClose(r.register(ID, "home_limit", "placeholder-limit", (p, a) -> {
            if (!(p instanceof Player online)) {
                return "";
            }
            int limit = commands.limit(online);
            return limit == Integer.MAX_VALUE ? r.text(p, "placeholder.unlimited") : String.valueOf(limit);
        }));
    }
}
