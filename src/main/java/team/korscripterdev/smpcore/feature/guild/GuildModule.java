package team.korscripterdev.smpcore.feature.guild;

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
import team.korscripterdev.smpcore.api.social.Guilds;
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
import java.util.Objects;

/**
 * Guilds stored in the database: ranks with configurable rights, invitations, open guilds, a guild home, a bank in
 * the default currency, alliances, guild and ally chat, rankings and a member menu. Provides the {@link Guilds} API.
 */
public final class GuildModule implements SmpModule, Listener {

    public static final String ID = "guild";
    private static final String P = GuildCommands.P;

    private final SMPCore core;
    private final GuildService service = new GuildService();
    private final GuildCommands commands;
    private volatile GuildSettings settings;

    public GuildModule(SMPCore core) {
        this.core = core;
        this.commands = new GuildCommands(core, this, service);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return GuildStore.MIGRATIONS;
    }

    GuildSettings settings() {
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
            return service.guildMembers(player.getUniqueId()).stream().filter(id -> !id.equals(player.getUniqueId()))
                    .map(id -> core.players().byId(id).map(k -> k.name()).orElse(null)).filter(Objects::nonNull).toList();
        };
    }

    private Suggester guildTags() {
        return call -> call.size() <= 1 ? service.all().stream().map(g -> g.tag).sorted(String.CASE_INSENSITIVE_ORDER).toList() : List.of();
    }

    private Suggester invitingGuilds() {
        return call -> {
            if (call.size() > 1 || !(call.sender() instanceof Player player)) {
                return List.of();
            }
            return service.invitesOf(player.getUniqueId(), System.currentTimeMillis()).stream()
                    .map(invite -> service.byId(invite.guild())).filter(Objects::nonNull).map(g -> g.tag).toList();
        };
    }

    @Override
    public void declare(Declarations d) {
        GuildCommands c = commands;
        SubcommandRouter guild = new SubcommandRouter()
                .route("create", List.of("cr"), P + "create", "{tag} {name}", c::create)
                .route("disband", List.of("db"), P + "use", "[{guild}]", c::disband, guildTags())
                .route("invite", List.of("inv"), P + "use", "{player}", c::invite, online())
                .route("accept", List.of("ac"), P + "use", "[{guild}]", c::accept, invitingGuilds())
                .route("deny", List.of("dn"), P + "use", "[{guild}]", c::deny, invitingGuilds())
                .route("join", List.of("jn"), P + "join", "{guild}", c::join, guildTags())
                .route("leave", List.of("lv"), P + "use", "", c::leave)
                .route("kick", List.of("kk"), P + "use", "{player}", c::kick, members())
                .route("promote", List.of("pr"), P + "use", "{player}", c::promote, members())
                .route("demote", List.of("de"), P + "use", "{player}", c::demote, members())
                .route("transfer", List.of("tf"), P + "use", "{player}", c::transfer, members())
                .route("info", List.of("i"), P + "use", "[{guild}]", c::info, guildTags())
                .route("list", List.of("ls"), P + "use", "[members|bank] [{page}]",
                        c::list, call -> call.size() <= 1 ? List.of("members", "bank") : List.of())
                .route("members", List.of("mb"), P + "use", "", call -> c.openMenu(call.player(), 0))
                .route("home", List.of("hm"), P + "home", "", c::home)
                .route("sethome", List.of("sh"), P + "use", "", c::setHome)
                .route("description", List.of("ds"), P + "use", "[{text}]", c::describe)
                .route("rename", List.of("rn"), P + "use", "{name}", c::rename)
                .route("tag", List.of("tg"), P + "use", "{tag}", c::retag)
                .route("open", List.of("op"), P + "use", "", c::open)
                .route("pvp", List.of("pv"), P + "use", "", c::friendlyFire)
                .route("bank", List.of("bk"), P + "bank", "", c::bank)
                .route("deposit", List.of("dp"), P + "bank", "{amount}", c::deposit)
                .route("withdraw", List.of("wd"), P + "bank", "{amount}", c::withdraw)
                .route("ally", List.of("al"), P + "use", "{guild}", c::ally, guildTags())
                .route("unally", List.of("ual"), P + "use", "{guild}", c::unally, guildTags())
                .fallback(call -> {
                    if (call.size() == 0) {
                        c.openMenu(call.player(), 0);
                    } else {
                        c.info(call);
                    }
                });
        d.command("guild", "gd").feature("info").permission(P + "use").usage("[{guild}]").router(guild);
        d.command("guildchat", "gc").feature("chat").permission(P + "chat").playerOnly().usage("{message}").handler(c::chat);
        d.command("allychat", "alc").feature("ally-chat").permission(P + "allychat").playerOnly().usage("{message}").handler(c::allyChat);

        d.feature("create").permission(P + "create").command("guild");
        d.feature("create-cost").setting("create-cost").integration("api:Economy");
        d.feature("names").setting("name-length").unitTested();
        d.feature("disband").permission(P + "use").command("guild");
        d.feature("disband-others").permission(P + "admin.disband").command("guild");
        d.feature("invite").permission(P + "use").command("guild");
        d.feature("invite-click").command("guild");
        d.feature("accept").permission(P + "use").command("guild");
        d.feature("deny").permission(P + "use").command("guild");
        d.feature("join-open").permission(P + "join").command("guild");
        d.feature("open").command("guild");
        d.feature("leave").permission(P + "use").command("guild").gui("dialog:guild-options");
        d.feature("kick").command("guild").gui("dialog:guild-options");
        d.feature("promote").command("guild").gui("dialog:guild-options");
        d.feature("demote").command("guild").gui("dialog:guild-options");
        d.feature("transfer").command("guild").gui("dialog:guild-options");
        d.feature("roles").setting("roles").unitTested();
        d.feature("member-limit").permission(P + "members.<n>").setting("default-members").unitTested();
        d.feature("info").permission(P + "use").command("guild");
        d.feature("list").permission(P + "use").command("guild");
        d.feature("ranking-bank").command("guild");
        d.feature("members-menu").permission(P + "use").command("guild").gui("chest:guild");
        d.feature("home").permission(P + "home").command("guild");
        d.feature("set-home").command("guild");
        d.feature("description").setting("description-length").command("guild");
        d.feature("rename").command("guild");
        d.feature("retag").command("guild");
        d.feature("friendly-fire").setting("friendly-fire").command("guild");
        d.feature("ally-protection").setting("protect-allies");
        d.feature("chat").permission(P + "chat").command("guildchat");
        d.feature("ally-chat").permission(P + "allychat").command("allychat");
        d.feature("ally").setting("max-allies").command("guild").unitTested();
        d.feature("unally").command("guild");
        d.feature("bank").permission(P + "bank").command("guild").integration("api:Economy");
        d.feature("deposit").permission(P + "bank").command("guild");
        d.feature("withdraw").permission(P + "bank").command("guild");
        d.feature("bank-payout").integration("api:Economy");
        d.feature("join-notices").setting("join-notices");
        d.feature("storage").unitTested();
        d.feature("api").integration("api:Guilds");
        d.feature("menu-entry").gui("dialog:menu");
        d.feature("placeholder-name").integration("PlaceholderAPI");
        d.feature("placeholder-tag").integration("PlaceholderAPI");
        d.feature("placeholder-role").integration("PlaceholderAPI");
        d.feature("placeholder-members").integration("PlaceholderAPI");
        d.feature("placeholder-online").integration("PlaceholderAPI");
        d.feature("placeholder-bank").integration("PlaceholderAPI");

        d.permission(P + "use", PermissionDefault.TRUE, "info");
        d.permission(P + "create", PermissionDefault.TRUE, "create");
        d.permission(P + "join", PermissionDefault.TRUE, "join-open");
        d.permission(P + "home", PermissionDefault.TRUE, "home");
        d.permission(P + "bank", PermissionDefault.TRUE, "bank");
        d.permission(P + "chat", PermissionDefault.TRUE, "chat");
        d.permission(P + "allychat", PermissionDefault.TRUE, "ally-chat");
        d.permission(P + "admin.disband", PermissionDefault.OP, "disband-others");
        d.permission(P + "members.unlimited", PermissionDefault.OP, "member-limit");
    }

    @Override
    public void enable(ModuleContext context) {
        settings = GuildSettings.read(context.settings());
        service.rules(settings.rules());
        GuildStore store = new GuildStore(core.database());
        service.load(store.loadAll());
        service.persistence(store);
        registerPlaceholders(context);
        context.listen(this);
        context.timer(() -> service.prune(System.currentTimeMillis()), 200, 200);
        context.provide(Guilds.class, service);
        core.mainMenu().add(new MainMenu.Entry("guild", MainMenu.Section.PLAYER, 58, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "guild.menu"), p -> Component.empty(), p -> commands.openMenu(p, 0)));
        context.onClose(() -> core.mainMenu().remove("guild"));
        context.onClose(() -> {
            service.persistence(GuildService.Persistence.NONE);
            service.clear();
        });
    }

    @Override
    public void reload(ModuleContext context) {
        settings = GuildSettings.read(context.settings());
        service.rules(settings.rules());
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
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = responsible(event.getDamager());
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        Guild guild = service.of(victim.getUniqueId());
        if (guild == null) {
            return;
        }
        if (guild == service.of(attacker.getUniqueId()) && !guild.friendlyFire && core.features().isActive(ID + ".friendly-fire")) {
            event.setCancelled(true);
            core.messages().actionBar(attacker, "guild.friendly-fire", Placeholder.unparsed("player", victim.getName()));
        } else if (settings.protectAllies() && service.allied(attacker.getUniqueId(), victim.getUniqueId())
                && core.features().isActive(ID + ".ally-protection")) {
            event.setCancelled(true);
            core.messages().actionBar(attacker, "guild.ally-protected", Placeholder.unparsed("player", victim.getName()));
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
        context.onClose(r.register(ID, "guild_name", "placeholder-name", (p, a) -> service.guildName(p.getUniqueId()).orElse("")));
        context.onClose(r.register(ID, "guild_tag", "placeholder-tag", (p, a) -> service.guildTag(p.getUniqueId()).orElse("")));
        context.onClose(r.register(ID, "guild_role", "placeholder-role", (p, a) -> {
            Guild guild = service.of(p.getUniqueId());
            Player online = p.getPlayer();
            return guild == null ? "" : online == null ? guild.role(p.getUniqueId()).id()
                    : commands.roleText(online, guild.role(p.getUniqueId()));
        }));
        context.onClose(r.register(ID, "guild_members", "placeholder-members", (p, a) -> {
            Guild guild = service.of(p.getUniqueId());
            return guild == null ? "0" : String.valueOf(guild.size());
        }));
        context.onClose(r.register(ID, "guild_online", "placeholder-online", (p, a) -> {
            Guild guild = service.of(p.getUniqueId());
            return guild == null ? "0" : String.valueOf(guild.members.keySet().stream().filter(id -> Bukkit.getPlayer(id) != null).count());
        }));
        context.onClose(r.register(ID, "guild_bank", "placeholder-bank", (p, a) -> {
            Guild guild = service.of(p.getUniqueId());
            return guild == null ? "" : commands.money(guild.bank);
        }));
    }
}
