package team.korscripterdev.smpcore.feature.friends;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.social.Friends;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;
import java.util.UUID;

/**
 * Friend requests, friend lists with favourites, join notices and a friends-only chat. Provides the {@link Friends} API.
 */
public final class FriendModule implements SmpModule, Listener {

    public static final String ID = "friends";
    private static final String P = FriendCommands.P;

    private final SMPCore core;
    private final FriendService service = new FriendService();
    private final FriendCommands commands;
    private volatile FriendSettings settings;

    public FriendModule(SMPCore core) {
        this.core = core;
        this.commands = new FriendCommands(core, this, service);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return FriendStore.MIGRATIONS;
    }

    FriendSettings settings() {
        return settings;
    }

    private Suggester known() {
        return call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of();
    }

    private Suggester friendNames() {
        return call -> {
            if (call.size() > 1 || !(call.sender() instanceof Player player)) {
                return List.of();
            }
            FriendService.Profile profile = service.cached(player.getUniqueId());
            return profile == null ? List.of() : names(profile.friends.keySet());
        };
    }

    private Suggester incomingNames() {
        return call -> {
            if (call.size() > 1 || !(call.sender() instanceof Player player)) {
                return List.of();
            }
            FriendService.Profile profile = service.cached(player.getUniqueId());
            return profile == null ? List.of() : names(profile.incoming.keySet());
        };
    }

    private List<String> names(java.util.Collection<UUID> ids) {
        return ids.stream().map(id -> core.players().byId(id).map(k -> k.name()).orElse(null)).filter(java.util.Objects::nonNull).toList();
    }

    @Override
    public void declare(Declarations d) {
        FriendCommands c = commands;
        SubcommandRouter friend = new SubcommandRouter()
                .route("add", List.of("a"), P + "use", "{player}", c::add, known())
                .route("accept", List.of("ac"), P + "use", "{player}", c::accept, incomingNames())
                .route("deny", List.of("dn"), P + "use", "{player}", c::deny, incomingNames())
                .route("cancel", List.of("cn"), P + "use", "{player}", c::cancel, known())
                .route("remove", List.of("rm"), P + "use", "{player}", c::remove, friendNames())
                .route("requests", List.of("rq"), P + "use", "", c::requests)
                .route("favourite", List.of("fav"), P + "use", "{player}", c::favourite, friendNames())
                .route("toggle", List.of("tg"), P + "use", "", c::toggleRequests)
                .route("notify", List.of("nt"), P + "use", "", c::toggleNotify)
                .route("list", List.of("ls"), P + "use", "", call -> c.openList(call.player(), 0))
                .fallback(call -> {
                    if (call.size() == 0) {
                        c.openList(call.player(), 0);
                    } else {
                        c.add(call);
                    }
                });
        d.command("friend", "fr").feature("request").permission(P + "use").playerOnly().usage("[{player}]").router(friend);
        d.command("friends", "frs").feature("list").permission(P + "use").playerOnly().handler(call -> c.openList(call.player(), 0));
        d.command("friendchat", "fc").feature("chat").permission(P + "chat").playerOnly().usage("{message}").handler(c::chat);

        d.feature("request").permission(P + "use").command("friend");
        d.feature("request-mutual").command("friend");
        d.feature("request-click").command("friend");
        d.feature("accept").permission(P + "use").command("friend");
        d.feature("deny").permission(P + "use").command("friend");
        d.feature("cancel").permission(P + "use").command("friend");
        d.feature("remove").permission(P + "use").command("friend").gui("dialog:friend-options");
        d.feature("requests").permission(P + "use").command("friend");
        d.feature("favourite").permission(P + "use").command("friend").gui("dialog:friend-options");
        d.feature("toggle-requests").permission(P + "use").command("friend");
        d.feature("bypass-toggle").permission(P + "bypass.toggle");
        d.feature("notify-toggle").permission(P + "use").command("friend");
        d.feature("list").permission(P + "use").command("friends").gui("chest:friends");
        d.feature("options").gui("dialog:friend-options");
        d.feature("message-button").gui("dialog:friend-options");
        d.feature("teleport-button").gui("dialog:friend-options");
        d.feature("join-notices").setting("join-notices");
        d.feature("login-summary").setting("login-summary");
        d.feature("pending-reminder").command("friend");
        d.feature("limit").permission(P + "limit.<n>").setting("default-limit");
        d.feature("outgoing-limit").setting("max-outgoing-requests");
        d.feature("chat").permission(P + "chat").command("friendchat");
        d.feature("api").integration("api:Friends");
        d.feature("menu-entry").gui("dialog:menu");

        d.permission(P + "use", PermissionDefault.TRUE, "request");
        d.permission(P + "chat", PermissionDefault.TRUE, "chat");
        d.permission(P + "bypass.toggle", PermissionDefault.OP, "bypass-toggle");
        d.permission(P + "limit.unlimited", PermissionDefault.OP, "limit");
        d.feature("placeholder-count").integration("PlaceholderAPI");
        d.feature("placeholder-online").integration("PlaceholderAPI");
        d.feature("placeholder-requests").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        settings = FriendSettings.read(context.settings());
        service.store(new FriendStore(core.database()));
        context.listen(this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            service.load(player.getUniqueId());
        }
        context.provide(Friends.class, service);
        core.mainMenu().add(new MainMenu.Entry("friends", MainMenu.Section.PLAYER, 55, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "friends.menu"), p -> Component.empty(), p -> commands.openList(p, 0)));
        context.onClose(() -> core.mainMenu().remove("friends"));
    }

    @Override
    public void reload(ModuleContext context) {
        settings = FriendSettings.read(context.settings());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        commands.joined(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        commands.left(event.getPlayer());
    }

    /** Friend lists are kept in memory for online players; offline players show nothing. */
    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        context.onClose(r.register(ID, "friends_count", "placeholder-count", (p, a) -> {
            FriendService.Profile profile = service.cached(p.getUniqueId());
            return profile == null ? "" : String.valueOf(profile.friends.size());
        }));
        context.onClose(r.register(ID, "friends_online", "placeholder-online", (p, a) -> {
            FriendService.Profile profile = service.cached(p.getUniqueId());
            return profile == null ? "" : String.valueOf(profile.friends.keySet().stream()
                    .filter(id -> org.bukkit.Bukkit.getPlayer(id) != null).count());
        }));
        context.onClose(r.register(ID, "friends_requests", "placeholder-requests", (p, a) -> {
            FriendService.Profile profile = service.cached(p.getUniqueId());
            return profile == null ? "" : String.valueOf(profile.incoming.size());
        }));
    }
}
