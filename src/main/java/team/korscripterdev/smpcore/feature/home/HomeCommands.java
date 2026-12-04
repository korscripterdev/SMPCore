package team.korscripterdev.smpcore.feature.home;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.api.teleport.Teleports;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Items;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

final class HomeCommands {

    static final String P = "smpcore.home.";
    private static final String M = HomeModule.ID;
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,24}");

    private final SMPCore core;
    private final HomeModule module;
    private final Map<UUID, Map<String, HomeStore.Home>> cache = new ConcurrentHashMap<>();

    HomeCommands(SMPCore core, HomeModule module) {
        this.core = core;
        this.module = module;
    }

    // cache

    CompletableFuture<Map<String, HomeStore.Home>> homes(UUID owner) {
        Map<String, HomeStore.Home> cached = cache.get(owner);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return module.store().load(owner).thenApply(list -> {
            Map<String, HomeStore.Home> map = new ConcurrentHashMap<>();
            list.forEach(home -> map.put(home.key(), home));
            if (org.bukkit.Bukkit.getPlayer(owner) != null) {
                cache.put(owner, map);
            }
            return map;
        });
    }

    void preload(UUID owner) {
        homes(owner);
    }

    void forget(UUID owner) {
        cache.remove(owner);
    }

    List<String> cachedNames(UUID owner) {
        Map<String, HomeStore.Home> map = cache.get(owner);
        return map == null ? List.of() : map.values().stream().map(HomeStore.Home::name).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    int limit(Player player) {
        return core.permissions().numericLimit(player, P + "limit", module.settings().defaultLimit());
    }

    // follow-up buttons

    private Button homeList(String ownerName) {
        Button button = ownerName == null
                ? Button.run(ButtonRole.INFO, "interactive.button.home-list", "homes")
                : Button.run(ButtonRole.INFO, "interactive.button.home-list", "homes", ownerName).permission(P + "admin.others");
        return button.hover("home.hover-list");
    }

    private Button newHome(String name) {
        Button button = name != null && NAME.matcher(name).matches()
                ? Button.suggest(ButtonRole.POSITIVE, "interactive.button.new-home", "sethome", name)
                : Button.suggest(ButtonRole.POSITIVE, "interactive.button.new-home", "sethome");
        return button.hover("home.hover-new");
    }

    /** No home by that name: offer the list, and for the player's own homes a /sethome with the name filled in. */
    private void unknown(Player player, String name, String ownerName) {
        core.messages().send(player, "home.unknown", Placeholder.unparsed("home", name));
        if (ownerName == null) {
            core.interactions().sendRow(player, M, homeList(null), newHome(name));
        } else {
            core.interactions().sendRow(player, M, homeList(ownerName));
        }
    }

    // commands

    void home(CommandCall call) throws CommandFailure {
        Player player = call.player();
        UUID owner = player.getUniqueId();
        String name;
        String ownerName = null;
        if (call.size() >= 2) {
            call.require(P + "admin.others");
            KnownPlayer known = call.known(0);
            owner = known.uuid();
            ownerName = known.name();
            name = call.arg(1);
        } else {
            name = call.size() == 1 ? call.arg(0) : null;
        }
        UUID target = owner;
        String otherName = ownerName;
        homes(owner).thenAccept(map -> core.sync(() -> {
            if (name == null) {
                if (map.size() == 1) {
                    teleport(player, map.values().iterator().next());
                } else if (map.containsKey(module.settings().defaultName())) {
                    teleport(player, map.get(module.settings().defaultName()));
                } else if (map.isEmpty()) {
                    core.messages().send(player, "home.none");
                    if (otherName == null) {
                        core.interactions().sendRow(player, M, newHome(null));
                    }
                } else {
                    openList(player, target, 0);
                }
                return;
            }
            HomeStore.Home home = map.get(name.toLowerCase(Locale.ROOT));
            if (home == null) {
                unknown(player, name, otherName);
                return;
            }
            teleport(player, home);
        }));
    }

    void teleport(Player player, HomeStore.Home home) {
        Location location = home.location();
        if (location == null) {
            core.messages().send(player, "home.world-missing", Placeholder.unparsed("world", home.world()));
            return;
        }
        Teleports teleports = core.services().get(Teleports.class).orElse(null);
        if (teleports == null) {
            core.messages().send(player, "home.teleport-unavailable");
            return;
        }
        teleports.teleport(player, location, "home").thenAccept(success -> {
            if (success) {
                HomeStore.Home visited = home.visited();
                Map<String, HomeStore.Home> map = cache.get(home.owner());
                if (map != null) {
                    map.put(visited.key(), visited);
                }
                module.store().save(visited);
                core.sync(() -> core.messages().send(player, "home.arrived", Placeholder.unparsed("home", home.name())));
            }
        });
    }

    void set(CommandCall call) throws CommandFailure {
        Player player = call.player();
        String name = call.argOr(0, module.settings().defaultName());
        if (!NAME.matcher(name).matches()) {
            throw new CommandFailure("home.invalid-name", Placeholder.unparsed("home", name));
        }
        String world = player.getWorld().getName();
        if (module.settings().disabledWorlds().contains(world) && !call.has(P + "bypass.world")) {
            throw new CommandFailure("home.world-blocked");
        }
        homes(player.getUniqueId()).thenAccept(map -> core.sync(() -> {
            HomeStore.Home previous = map.get(name.toLowerCase(Locale.ROOT));
            int limit = limit(player);
            if (previous == null && map.size() >= limit) {
                core.messages().send(player, "home.limit", Placeholder.unparsed("limit", String.valueOf(limit)));
                core.interactions().sendRow(player, M, homeList(null));
                return;
            }
            HomeStore.Home home = HomeStore.Home.at(player.getUniqueId(), previous == null ? name : previous.name(), player.getLocation(), previous);
            map.put(home.key(), home);
            module.store().save(home);
            core.messages().send(player, previous == null ? "home.set" : "home.moved", Placeholder.unparsed("home", home.name()),
                    Placeholder.unparsed("count", String.valueOf(map.size())),
                    Placeholder.unparsed("limit", limit == Integer.MAX_VALUE ? "∞" : String.valueOf(limit)));
        }));
    }

    void delete(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        UUID owner = player.getUniqueId();
        String name = call.arg(0);
        String ownerName = null;
        if (call.size() >= 2) {
            call.require(P + "admin.others");
            KnownPlayer known = call.known(0);
            owner = known.uuid();
            ownerName = known.name();
            name = call.arg(1);
        }
        String target = name;
        UUID ownerId = owner;
        String otherName = ownerName;
        homes(owner).thenAccept(map -> core.sync(() -> {
            HomeStore.Home found = map.get(target.toLowerCase(Locale.ROOT));
            if (found == null) {
                unknown(player, target, otherName);
                return;
            }
            core.interactions().confirm(player, M, "home.confirm-delete",
                    new TagResolver[]{Placeholder.unparsed("home", found.name())}, () -> {
                        boolean allowed = core.permissions().has(player, P + "delete")
                                && (otherName == null || core.permissions().has(player, P + "admin.others"));
                        if (!allowed) {
                            core.messages().send(player, "command.no-permission");
                            return;
                        }
                        HomeStore.Home removed = map.remove(found.key());
                        if (removed == null) {
                            unknown(player, target, otherName);
                            return;
                        }
                        module.store().delete(ownerId, removed.name());
                        if (otherName != null) {
                            core.audit().log(LogCategory.ADMINISTRATION, player.getName(), "delete home " + removed.name(), ownerId.toString());
                        }
                        core.messages().send(player, "home.deleted", Placeholder.unparsed("home", removed.name()));
                    });
        }));
    }

    void rename(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(2);
        rename(player, call.arg(0), call.arg(1));
    }

    private void rename(Player player, String from, String to) {
        if (!NAME.matcher(to).matches()) {
            core.messages().send(player, "home.invalid-name", Placeholder.unparsed("home", to));
            return;
        }
        homes(player.getUniqueId()).thenAccept(map -> core.sync(() -> {
            HomeStore.Home home = map.get(from.toLowerCase(Locale.ROOT));
            if (home == null) {
                unknown(player, from, null);
                return;
            }
            if (!from.equalsIgnoreCase(to) && map.containsKey(to.toLowerCase(Locale.ROOT))) {
                core.messages().send(player, "home.exists", Placeholder.unparsed("home", to));
                return;
            }
            map.remove(home.key());
            HomeStore.Home renamed = home.withName(to);
            map.put(renamed.key(), renamed);
            module.store().rename(home, to);
            core.messages().send(player, "home.renamed", Placeholder.unparsed("home", home.name()), Placeholder.unparsed("name", to));
        }));
    }

    void icon(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Material held = player.getInventory().getItemInMainHand().getType();
        if (held.isAir()) {
            throw new CommandFailure("home.icon-hold");
        }
        update(player, call.arg(0), home -> home.withIcon(held.name()), "home.icon-set");
    }

    void share(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        update(player, call.arg(0), home -> home.withShared(!home.shared()), null);
    }

    private void update(Player player, String name, java.util.function.UnaryOperator<HomeStore.Home> change, String key) {
        homes(player.getUniqueId()).thenAccept(map -> core.sync(() -> {
            HomeStore.Home home = map.get(name.toLowerCase(Locale.ROOT));
            if (home == null) {
                unknown(player, name, null);
                return;
            }
            HomeStore.Home updated = change.apply(home);
            map.put(updated.key(), updated);
            module.store().save(updated);
            String message = key != null ? key : (updated.shared() ? "home.public" : "home.private");
            core.messages().send(player, message, Placeholder.unparsed("home", home.name()));
        }));
    }

    void visit(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(2);
        KnownPlayer owner = call.known(0);
        String name = call.arg(1);
        boolean admin = call.has(P + "admin.others");
        homes(owner.uuid()).thenAccept(map -> core.sync(() -> {
            HomeStore.Home home = map.get(name.toLowerCase(Locale.ROOT));
            if (home == null || (!home.shared() && !admin)) {
                core.messages().send(player, "home.not-public", Placeholder.unparsed("player", owner.name()), Placeholder.unparsed("home", name));
                return;
            }
            teleport(player, home);
        }));
    }

    void list(CommandCall call) throws CommandFailure {
        Player player = call.player();
        UUID owner = player.getUniqueId();
        if (call.size() >= 1) {
            KnownPlayer other = call.known(0);
            if (!other.uuid().equals(owner)) {
                call.require(P + "admin.others");
            }
            owner = other.uuid();
        }
        openList(player, owner, 0);
    }

    void openList(Player viewer, UUID owner, int page) {
        homes(owner).thenAccept(map -> core.sync(() -> {
            List<HomeStore.Home> homes = new ArrayList<>(map.values());
            homes.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
            boolean own = owner.equals(viewer.getUniqueId());
            new PagedMenu<>(core.messages(), "home.menu-title", homes, 6, (v, home) -> new PagedMenu.Entry(
                    Items.icon(Items.material(home.icon(), module.settings().defaultIcon()),
                            core.messages().render(v, "home.item", Placeholder.unparsed("home", home.name())),
                            core.messages().lines(v, own ? "home.item-lore" : "home.item-lore-other",
                                    Placeholder.unparsed("world", home.world()), Placeholder.unparsed("x", String.valueOf((int) home.x())),
                                    Placeholder.unparsed("y", String.valueOf((int) home.y())), Placeholder.unparsed("z", String.valueOf((int) home.z())),
                                    Placeholder.unparsed("created", Times.date(home.created())), Placeholder.unparsed("visits", String.valueOf(home.visits())),
                                    Placeholder.component("visibility", core.messages().render(v, home.shared() ? "home.state-public" : "home.state-private")))),
                    (clicker, click) -> {
                        clicker.closeInventory();
                        if (click.isRightClick() && own) {
                            openOptions(clicker, home);
                        } else {
                            teleport(clicker, home);
                        }
                    })).open(viewer, page);
        }));
    }

    private void openOptions(Player player, HomeStore.Home home) {
        List<io.papermc.paper.registry.data.dialog.ActionButton> buttons = new ArrayList<>();
        buttons.add(core.dialogs().button(player, core.messages().render(player, "home.option-teleport"), Component.empty(),
                p -> teleport(p, home)));
        buttons.add(core.dialogs().button(player, core.messages().render(player, "home.option-rename"), Component.empty(),
                p -> core.dialogs().textInput(p, core.messages().render(p, "home.option-rename"),
                        core.messages().render(p, "home.option-rename-label"), home.name(), 24, value -> rename(p, home.name(), value))));
        buttons.add(core.dialogs().button(player, core.messages().render(player, "home.option-move"), Component.empty(),
                p -> core.commands().execute(core.commands().spec("sethome"), p, core.commands().settings("sethome").name(), new String[]{home.name()})));
        if (core.permissions().has(player, P + "public")) {
            buttons.add(core.dialogs().button(player, core.messages().render(player, home.shared() ? "home.option-private" : "home.option-public"),
                    Component.empty(), p -> update(p, home.name(), h -> h.withShared(!h.shared()), null)));
        }
        buttons.add(core.dialogs().button(player, core.messages().render(player, "home.option-icon"), Component.empty(), p -> {
            Material held = p.getInventory().getItemInMainHand().getType();
            if (held.isAir()) {
                core.messages().send(p, "home.icon-hold");
            } else {
                update(p, home.name(), h -> h.withIcon(held.name()), "home.icon-set");
            }
        }));
        buttons.add(core.dialogs().button(player, core.messages().render(player, "home.option-delete"), Component.empty(),
                p -> core.dialogs().confirm(p, core.messages().render(p, "home.option-delete"),
                        List.of(core.messages().render(p, "home.confirm-delete", Placeholder.unparsed("home", home.name()))),
                        q -> core.commands().execute(core.commands().spec("delhome"), q, core.commands().settings("delhome").name(),
                                new String[]{home.name()}))));
        core.dialogs().showMenu(player, core.messages().render(player, "home.item", Placeholder.unparsed("home", home.name())),
                List.of(), buttons, 2);
    }
}
