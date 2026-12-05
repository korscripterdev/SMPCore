package team.korscripterdev.smpcore.feature.party;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.social.Parties;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Parties: invitations, a leader who can remove members and hand over, friendly fire, party chat, teleporting to
 * members and a member menu. Parties live in memory. Provides the {@link Parties} API.
 */
public final class PartyModule implements SmpModule, Listener {

    public static final String ID = "party";
    private static final String P = PartyCommands.P;

    private final SMPCore core;
    private final PartyService service = new PartyService();
    private final PartyCommands commands;
    private volatile PartySettings settings;

    public PartyModule(SMPCore core) {
        this.core = core;
        this.commands = new PartyCommands(core, this, service);
    }

    @Override
    public String id() {
        return ID;
    }

    PartySettings settings() {
        return settings;
    }

    private Suggester online() {
        return call -> call.size() <= 1 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
    }

    private Suggester members() {
        return call -> {
            if (call.size() > 1 || !(call.sender() instanceof Player player)) {
                return List.of();
            }
            return names(service.partyMembers(player.getUniqueId()).stream().filter(id -> !id.equals(player.getUniqueId())).toList());
        };
    }

    private Suggester inviters() {
        return call -> {
            if (call.size() > 1 || !(call.sender() instanceof Player player)) {
                return List.of();
            }
            return names(service.invitesOf(player.getUniqueId(), System.currentTimeMillis()).stream()
                    .map(PartyService.Invite::inviter).toList());
        };
    }

    private Suggester partyPlayers() {
        return call -> call.size() <= 1 ? names(service.parties().stream().flatMap(p -> p.members.stream()).toList()) : List.of();
    }

    private List<String> names(List<UUID> ids) {
        return ids.stream().map(id -> core.players().byId(id).map(k -> k.name()).orElse(null)).filter(Objects::nonNull).toList();
    }

    @Override
    public void declare(Declarations d) {
        PartyCommands c = commands;
        SubcommandRouter party = new SubcommandRouter()
                .route("create", List.of("cr"), P + "use", "", c::create)
                .route("invite", List.of("inv"), P + "use", "{player}", c::invite, online())
                .route("accept", List.of("ac"), P + "use", "[{player}]", c::accept, inviters())
                .route("deny", List.of("dn"), P + "use", "[{player}]", c::deny, inviters())
                .route("join", List.of("jn"), P + "join", "{player}", c::join, partyPlayers())
                .route("leave", List.of("lv"), P + "use", "", c::leave)
                .route("kick", List.of("kk"), P + "use", "{player}", c::kick, members())
                .route("leader", List.of("ld"), P + "use", "{player}", c::leader, members())
                .route("disband", List.of("db"), P + "use", "[{player}]", c::disband, partyPlayers())
                .route("info", List.of("i"), P + "use", "[{player}]", c::info, partyPlayers())
                .route("pvp", List.of("pv"), P + "friendlyfire", "", c::friendlyFire)
                .route("open", List.of("op"), P + "open", "", c::open)
                .route("tp", List.of("t"), P + "teleport", "[{player}]", c::teleport, members())
                .route("list", List.of("ls"), P + "use", "", call -> c.openList(call.player(), 0))
                .fallback(call -> {
                    if (call.size() == 0) {
                        c.openList(call.player(), 0);
                    } else {
                        c.invite(call);
                    }
                });
        d.command("party", "pt").feature("invite").permission(P + "use").usage("[{player}]").router(party);
        d.command("partychat", "pc").feature("chat").permission(P + "chat").playerOnly().usage("{message}").handler(c::chat);

        d.feature("create").permission(P + "use").command("party");
        d.feature("invite").permission(P + "use").command("party");
        d.feature("invite-click").command("party");
        d.feature("invite-expiry").setting("invite-expiry");
        d.feature("auto-create").setting("auto-create").command("party");
        d.feature("members-invite").setting("members-may-invite");
        d.feature("accept").permission(P + "use").command("party");
        d.feature("deny").permission(P + "use").command("party");
        d.feature("join-open").permission(P + "join").command("party");
        d.feature("open").permission(P + "open").command("party");
        d.feature("leave").permission(P + "use").command("party").gui("dialog:party-options");
        d.feature("kick").permission(P + "use").command("party").gui("dialog:party-options");
        d.feature("transfer").permission(P + "use").command("party").gui("dialog:party-options");
        d.feature("leader-handover").unitTested();
        d.feature("offline-grace").setting("offline-grace").unitTested();
        d.feature("disband").permission(P + "use").command("party");
        d.feature("disband-others").permission(P + "admin.disband").command("party");
        d.feature("info").permission(P + "use").command("party");
        d.feature("info-others").permission(P + "info.others").command("party");
        d.feature("list").permission(P + "use").command("party").gui("chest:party");
        d.feature("friendly-fire").permission(P + "friendlyfire").setting("friendly-fire").command("party");
        d.feature("chat").permission(P + "chat").command("partychat");
        d.feature("teleport").permission(P + "teleport").command("party").gui("dialog:party-options");
        d.feature("size-limit").permission(P + "size.<n>").setting("default-size").unitTested();
        d.feature("rejoin-summary").setting("rejoin-summary");
        d.feature("api").integration("api:Parties");
        d.feature("menu-entry").gui("dialog:menu");
        d.feature("placeholder-in").integration("PlaceholderAPI");
        d.feature("placeholder-leader").integration("PlaceholderAPI");
        d.feature("placeholder-size").integration("PlaceholderAPI");
        d.feature("placeholder-online").integration("PlaceholderAPI");
        d.feature("placeholder-members").integration("PlaceholderAPI");

        d.permission(P + "use", PermissionDefault.TRUE, "invite");
        d.permission(P + "join", PermissionDefault.TRUE, "join-open");
        d.permission(P + "open", PermissionDefault.TRUE, "open");
        d.permission(P + "friendlyfire", PermissionDefault.TRUE, "friendly-fire");
        d.permission(P + "chat", PermissionDefault.TRUE, "chat");
        d.permission(P + "teleport", PermissionDefault.TRUE, "teleport");
        d.permission(P + "info.others", PermissionDefault.OP, "info-others");
        d.permission(P + "admin.disband", PermissionDefault.OP, "disband-others");
        d.permission(P + "size.unlimited", PermissionDefault.OP, "size-limit");
    }

    @Override
    public void enable(ModuleContext context) {
        settings = PartySettings.read(context.settings());
        registerPlaceholders(context);
        context.listen(this);
        context.timer(commands::sweep, 100, 100);
        context.provide(Parties.class, service);
        core.mainMenu().add(new MainMenu.Entry("party", MainMenu.Section.PLAYER, 57, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "party.menu"), p -> Component.empty(), p -> commands.openList(p, 0)));
        context.onClose(() -> core.mainMenu().remove("party"));
        context.onClose(service::clear);
    }

    @Override
    public void reload(ModuleContext context) {
        settings = PartySettings.read(context.settings());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        commands.joinedServer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        commands.leftServer(event.getPlayer());
    }

    /** Before the combat module, so blocked hits never tag anyone. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !core.features().isActive(ID + ".friendly-fire")) {
            return;
        }
        Player attacker = responsible(event.getDamager());
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        PartyService.Party party = service.of(victim.getUniqueId());
        if (party != null && !party.friendlyFire && party == service.of(attacker.getUniqueId())) {
            event.setCancelled(true);
            core.messages().actionBar(attacker, "party.friendly-fire", Placeholder.unparsed("player", victim.getName()));
        }
    }

    private static Player responsible(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player) {
            return player;
        }
        return null;
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        context.onClose(r.register(ID, "party_in", "placeholder-in",
                (p, a) -> r.yesNo(p, service.of(p.getUniqueId()) != null)));
        context.onClose(r.register(ID, "party_leader", "placeholder-leader", (p, a) -> {
            PartyService.Party party = service.of(p.getUniqueId());
            return party == null ? "" : core.players().byId(party.leader).map(k -> k.name()).orElse("");
        }));
        context.onClose(r.register(ID, "party_size", "placeholder-size", (p, a) -> {
            PartyService.Party party = service.of(p.getUniqueId());
            return party == null ? "0" : String.valueOf(party.size());
        }));
        context.onClose(r.register(ID, "party_online", "placeholder-online", (p, a) -> {
            PartyService.Party party = service.of(p.getUniqueId());
            return party == null ? "0" : String.valueOf(party.members.stream().filter(id -> Bukkit.getPlayer(id) != null).count());
        }));
        context.onClose(r.register(ID, "party_members", "placeholder-members", (p, a) -> {
            PartyService.Party party = service.of(p.getUniqueId());
            return party == null ? "" : names(party.members).stream().collect(Collectors.joining(", "));
        }));
    }
}
