package team.korscripterdev.smpcore.feature.tablist;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.scheduler.BukkitTask;
import team.korscripterdev.smpcore.api.chat.PlayerMeta;
import team.korscripterdev.smpcore.api.social.Guilds;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The player list: a header and footer in each player's language, names with prefix, suffix and guild tag, an
 * order by permission or group weight, and optionally only the players of the same world or world group. Steps
 * aside for another player list plugin as {@code policy} says. Everything runs on the main thread.
 */
public final class TabListModule implements SmpModule, Listener {

    public static final String ID = "tablist";
    static final String P = "smpcore.tablist.";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final SMPCore core;
    private volatile TabListSettings settings;
    private ModuleContext context;
    private BukkitTask task;
    private boolean active;
    private boolean refreshQueued;
    // what SMPCore last set, so nothing is sent again while it is unchanged and everything can be undone
    private final Map<UUID, Component> names = new HashMap<>();
    private final Map<UUID, Integer> orders = new HashMap<>();
    private final Map<UUID, Component> headers = new HashMap<>();
    private final Map<UUID, Component> footers = new HashMap<>();
    /** Viewer to the players SMPCore took out of their list because they are in another world. */
    private final Map<UUID, Set<UUID>> unlisted = new HashMap<>();

    public TabListModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    private Suggester online() {
        return call -> call.size() <= 1 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
    }

    @Override
    public void declare(Declarations d) {
        SubcommandRouter router = new SubcommandRouter()
                .route("info", List.of("i"), P + "info", "[{player}]", this::info, online())
                .route("refresh", List.of("rf"), P + "refresh", "", this::refreshCommand)
                .fallback(this::info);
        d.command("tablist", "tl").feature("info").permission(P + "info").usage("[{player}]").router(router);

        d.feature("header").setting("header");
        d.feature("footer").setting("footer");
        d.feature("translated").setting("header");
        d.feature("custom-text").setting("header").setting("footer");
        d.feature("header-values").setting("header");
        d.feature("placeholders").setting("name-format");
        d.feature("name-format").setting("name-format");
        d.feature("prefix").setting("name-format").integration("api:PlayerMeta");
        d.feature("suffix").setting("name-format").integration("api:PlayerMeta");
        d.feature("guild-tag").setting("guild-tag-format").integration("api:Guilds");
        d.feature("sort-weight").permission(P + "weight.<n>").setting("sort.permission-weights").unitTested();
        d.feature("sort-group").setting("sort.groups").integration("api:PlayerMeta").unitTested();
        d.feature("per-world").setting("per-world.enabled").unitTested();
        d.feature("world-groups").setting("per-world.groups").unitTested();
        d.feature("refresh").setting("refresh-interval");
        d.feature("policy").setting("policy").setting("external-plugins").unitTested();
        d.feature("info").permission(P + "info").command("tablist");
        d.feature("refresh-command").permission(P + "refresh").command("tablist");
        d.permission(P + "info", PermissionDefault.OP, "info");
        d.permission(P + "refresh", PermissionDefault.OP, "refresh-command");
    }

    @Override
    public void enable(ModuleContext context) {
        this.context = context;
        settings = TabListSettings.read(context.settings());
        context.listen(this);
        schedule();
        context.onClose(this::clearAll);
    }

    @Override
    public void reload(ModuleContext context) {
        this.context = context;
        settings = TabListSettings.read(context.settings());
        schedule();
    }

    private void schedule() {
        if (task != null) {
            task.cancel();
        }
        long period = Math.max(10L, settings.interval().toMillis() / 50L);
        task = context.timer(this::refresh, 1L, period);
    }

    private boolean on(String feature) {
        return core.features().isActive(ID + "." + feature);
    }

    private boolean externalRunning(TabListSettings s) {
        for (String plugin : s.externalPlugins()) {
            if (Bukkit.getPluginManager().isPluginEnabled(plugin)) {
                return true;
            }
        }
        return false;
    }

    /** Refreshes the list for everyone on the next tick, once however often it is asked for. */
    private void refreshSoon() {
        if (!refreshQueued && context != null) {
            refreshQueued = true;
            context.later(() -> {
                refreshQueued = false;
                refresh();
            }, 1L);
        }
    }

    void refresh() {
        TabListSettings s = settings;
        if (!TabListSettings.manages(s.policy(), externalRunning(s))) {
            if (active) {
                clearAll();
            }
            active = false;
            return;
        }
        active = true;
        Collection<? extends Player> players = Bukkit.getOnlinePlayers();
        PlayerMeta meta = core.services().get(PlayerMeta.class).orElse(null);
        Guilds guilds = core.services().get(Guilds.class).orElse(null);
        for (Player player : players) {
            updateName(player, s, meta, guilds);
            updateOrder(player, s, meta);
        }
        String tps = String.format(Locale.ROOT, "%.1f", Math.min(20.0, Bukkit.getTPS()[0]));
        String mspt = String.format(Locale.ROOT, "%.1f", Bukkit.getAverageTickTime());
        String time = LocalTime.now().format(TIME);
        for (Player viewer : players) {
            updateVisibility(viewer, players, s);
            updateHeaderAndFooter(viewer, s, players, tps, mspt, time);
        }
    }

    private String fill(Player player, String text) {
        return on("placeholders") ? core.placeholders().apply(player, text, MiniMessage.miniMessage()::escapeTags) : text;
    }

    private void updateName(Player player, TabListSettings s, PlayerMeta meta, Guilds guilds) {
        UUID id = player.getUniqueId();
        if (!on("name-format")) {
            if (names.remove(id) != null) {
                player.playerListName(null);
            }
            return;
        }
        Component guildTag = Component.empty();
        if (guilds != null && on("guild-tag")) {
            String tag = guilds.guildTag(id).orElse(null);
            if (tag != null) {
                guildTag = core.messages().deserialize(s.guildTagFormat(), Placeholder.unparsed("tag", tag));
            }
        }
        Component name = core.messages().deserialize(fill(player, s.nameFormat()),
                Placeholder.component("prefix", meta != null && on("prefix") ? meta.prefix(player) : Component.empty()),
                Placeholder.component("suffix", meta != null && on("suffix") ? meta.suffix(player) : Component.empty()),
                Placeholder.unparsed("group", meta == null ? "" : meta.group(player)),
                Placeholder.unparsed("player", player.getName()),
                Placeholder.component("display_name", player.displayName()),
                Placeholder.component("guild_tag", guildTag),
                Placeholder.unparsed("ping", String.valueOf(player.getPing())),
                Placeholder.unparsed("world", player.getWorld().getName()));
        if (!name.equals(names.get(id))) {
            player.playerListName(name);
            names.put(id, name);
        }
    }

    /**
     * The highest {@code smpcore.tablist.weight.<n>} the player was given, or -1. Only nodes that were set count:
     * operators would otherwise pass every check and all be listed first.
     */
    private static int permissionWeight(Player player) {
        int best = -1;
        String start = P + "weight.";
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (info.getValue() && info.getPermission().startsWith(start)) {
                try {
                    best = Math.max(best, Math.min(TabListSettings.MAX_WEIGHT,
                            Integer.parseInt(info.getPermission().substring(start.length()))));
                } catch (NumberFormatException ignored) {
                    // not a number, such as a wildcard
                }
            }
        }
        return best;
    }

    private int weightOf(Player player, TabListSettings s, PlayerMeta meta) {
        int permission = on("sort-weight") ? permissionWeight(player) : -1;
        String group = meta != null && on("sort-group") ? meta.group(player) : null;
        return s.weight(permission, group);
    }

    private void updateOrder(Player player, TabListSettings s, PlayerMeta meta) {
        UUID id = player.getUniqueId();
        if (!on("sort-weight") && !on("sort-group")) {
            if (orders.remove(id) != null) {
                player.setPlayerListOrder(0);
            }
            return;
        }
        int weight = weightOf(player, s, meta);
        if (!Objects.equals(orders.get(id), weight)) {
            player.setPlayerListOrder(weight);
            orders.put(id, weight);
        }
    }

    private boolean sameList(TabListSettings s, Player a, Player b) {
        if (!s.perWorld() || !on("per-world")) {
            return true;
        }
        String first = a.getWorld().getName();
        String second = b.getWorld().getName();
        return on("world-groups") ? s.sameList(first, second) : first.equals(second);
    }

    private void updateVisibility(Player viewer, Collection<? extends Player> players, TabListSettings s) {
        Set<UUID> ours = unlisted.computeIfAbsent(viewer.getUniqueId(), k -> new HashSet<>());
        for (Player other : players) {
            if (other == viewer) {
                continue;
            }
            UUID id = other.getUniqueId();
            if (sameList(s, viewer, other)) {
                // only players SMPCore took out go back in: a vanish plugin's choice is left alone
                if (ours.remove(id) && viewer.canSee(other)) {
                    viewer.listPlayer(other);
                }
            } else if (!ours.contains(id) && viewer.canSee(other) && viewer.isListed(other) && viewer.unlistPlayer(other)) {
                ours.add(id);
            }
        }
    }

    private int visibleCount(Player viewer, Collection<? extends Player> players) {
        int count = 0;
        for (Player other : players) {
            if (viewer.canSee(other)) {
                count++;
            }
        }
        return count;
    }

    private Component text(Player viewer, List<String> custom, String key, TagResolver resolvers) {
        String raw = !custom.isEmpty() && on("custom-text") ? String.join("\n", custom)
                : on("translated") ? core.messages().raw(core.messages().localeOf(viewer), key) : null;
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return core.messages().deserialize(fill(viewer, raw), resolvers);
    }

    private void updateHeaderAndFooter(Player viewer, TabListSettings s, Collection<? extends Player> players,
                                       String tps, String mspt, String time) {
        TagResolver resolvers = on("header-values") ? TagResolver.resolver(
                Placeholder.unparsed("online", String.valueOf(visibleCount(viewer, players))),
                Placeholder.unparsed("max", String.valueOf(Bukkit.getMaxPlayers())),
                Placeholder.unparsed("tps", tps),
                Placeholder.unparsed("mspt", mspt),
                Placeholder.unparsed("ping", String.valueOf(viewer.getPing())),
                Placeholder.unparsed("world", viewer.getWorld().getName()),
                Placeholder.unparsed("player", viewer.getName()),
                Placeholder.unparsed("time", time))
                : TagResolver.resolver(Placeholder.unparsed("online", ""), Placeholder.unparsed("max", ""),
                Placeholder.unparsed("tps", ""), Placeholder.unparsed("mspt", ""), Placeholder.unparsed("ping", ""),
                Placeholder.unparsed("world", ""), Placeholder.unparsed("player", ""), Placeholder.unparsed("time", ""));
        Component header = on("header") ? text(viewer, s.header(), "tablist.header", resolvers) : Component.empty();
        Component footer = on("footer") ? text(viewer, s.footer(), "tablist.footer", resolvers) : Component.empty();
        UUID id = viewer.getUniqueId();
        if (!header.equals(headers.get(id)) || !footer.equals(footers.get(id))) {
            viewer.sendPlayerListHeaderAndFooter(header, footer);
            headers.put(id, header);
            footers.put(id, footer);
        }
    }

    /** Gives every player back the list as the server would show it without SMPCore. */
    private void clearAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (names.containsKey(id)) {
                player.playerListName(null);
            }
            if (orders.containsKey(id)) {
                player.setPlayerListOrder(0);
            }
            if (headers.containsKey(id)) {
                player.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
            }
            for (UUID other : unlisted.getOrDefault(id, Set.of())) {
                Player target = Bukkit.getPlayer(other);
                if (target != null && player.canSee(target)) {
                    player.listPlayer(target);
                }
            }
        }
        names.clear();
        orders.clear();
        headers.clear();
        footers.clear();
        unlisted.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        refreshSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void changedWorld(PlayerChangedWorldEvent event) {
        refreshSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void left(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        names.remove(id);
        orders.remove(id);
        headers.remove(id);
        footers.remove(id);
        // the server keeps who a viewer unlisted by UUID; entries for players who left stay, so they are listed
        // again when they return to a shared world
        unlisted.remove(id);
        refreshSoon();
    }

    private void info(CommandCall call) throws CommandFailure {
        Player target = call.size() > 0 ? call.online(0) : call.player();
        TabListSettings s = settings;
        if (!active) {
            call.reply("tablist.inactive", Placeholder.unparsed("policy", s.policy().name()),
                    Placeholder.unparsed("plugins", String.join(", ", s.externalPlugins())));
            return;
        }
        PlayerMeta meta = core.services().get(PlayerMeta.class).orElse(null);
        String group = meta == null ? "" : meta.group(target);
        int permission = permissionWeight(target);
        call.reply("tablist.info-header", Placeholder.unparsed("player", target.getName()));
        call.reply("tablist.info-name", Placeholder.component("name",
                Objects.requireNonNullElse(names.get(target.getUniqueId()), Component.text(target.getName()))));
        call.reply("tablist.info-weight", Placeholder.unparsed("weight", String.valueOf(weightOf(target, s, meta))),
                Placeholder.unparsed("permission_weight", String.valueOf(Math.max(0, permission))),
                Placeholder.unparsed("group", group.isEmpty() ? "-" : group),
                Placeholder.unparsed("group_weight", String.valueOf(s.weight(-1, group))));
        long hidden = unlisted.getOrDefault(target.getUniqueId(), Set.of()).stream().filter(id -> Bukkit.getPlayer(id) != null).count();
        call.reply("tablist.info-world", Placeholder.unparsed("world", target.getWorld().getName()),
                Placeholder.unparsed("hidden", String.valueOf(hidden)));
    }

    private void refreshCommand(CommandCall call) {
        refresh();
        if (active) {
            call.reply("tablist.refreshed", Placeholder.unparsed("count", String.valueOf(Bukkit.getOnlinePlayers().size())));
        } else {
            TabListSettings s = settings;
            call.reply("tablist.inactive", Placeholder.unparsed("policy", s.policy().name()),
                    Placeholder.unparsed("plugins", String.join(", ", s.externalPlugins())));
        }
    }
}
