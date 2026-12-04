package team.korscripterdev.smpcore.feature.teleport;

import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import team.korscripterdev.smpcore.api.social.Friends;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Heads;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

final class TpaCommands {

    static final String P = "smpcore.tpa.";
    private static final int HISTORY_PAGE = 8;

    private final SMPCore core;
    private final TeleportModule module;

    TpaCommands(SMPCore core, TeleportModule module) {
        this.core = core;
        this.module = module;
    }

    private TpaService tpa() {
        return module.tpa();
    }

    private TeleportService teleports() {
        return module.teleports();
    }

    private String label(String commandId) {
        return core.commands().settings(commandId).name();
    }

    // requests

    void request(CommandCall call) throws CommandFailure {
        send(call.player(), call.online(0), false);
    }

    void requestHere(CommandCall call) throws CommandFailure {
        send(call.player(), call.online(0), true);
    }

    private void send(Player sender, Player target, boolean here) throws CommandFailure {
        if (sender.equals(target)) {
            throw new CommandFailure("player.self");
        }
        TpaService.Profile targetProfile = tpa().profile(target.getUniqueId());
        boolean bypass = core.permissions().has(sender, P + "bypass.toggle");
        if (!bypass && (!targetProfile.settings.accepting() || targetProfile.blocked.contains(sender.getUniqueId()))) {
            throw new CommandFailure("tpa.not-accepting", Placeholder.unparsed("player", target.getName()));
        }
        if (tpa().find(sender.getUniqueId(), target.getUniqueId()) != null) {
            throw new CommandFailure("tpa.already", Placeholder.unparsed("player", target.getName()));
        }
        TeleportSettings s = teleports().settings();
        if (tpa().outgoing(sender.getUniqueId()).size() >= s.maxOutgoing()) {
            throw new CommandFailure("tpa.too-many-out", Placeholder.unparsed("count", String.valueOf(s.maxOutgoing())));
        }
        if (tpa().incoming(target.getUniqueId()).size() >= s.maxIncoming()) {
            throw new CommandFailure("tpa.too-many-in", Placeholder.unparsed("player", target.getName()));
        }
        TpaService.Request request = tpa().add(sender.getUniqueId(), target.getUniqueId(), here);
        if (tpa().autoAccepts(target.getUniqueId(), sender.getUniqueId())) {
            tpa().remove(request);
            core.messages().send(target, "tpa.auto-accepted", Placeholder.unparsed("player", sender.getName()));
            core.messages().send(sender, "tpa.accepted-sender", Placeholder.unparsed("player", target.getName()));
            perform(request, sender, target);
            return;
        }
        long seconds = s.requestTimeout().toSeconds();
        core.messages().send(sender, here ? "tpa.sent-here" : "tpa.sent", Placeholder.unparsed("player", target.getName()),
                Placeholder.unparsed("seconds", String.valueOf(seconds)));
        notifyTarget(target, sender, here, seconds);
    }

    private void notifyTarget(Player target, Player sender, boolean here, long seconds) {
        TpaService.Profile profile = tpa().profile(target.getUniqueId());
        Component accept = core.messages().render(target, "tpa.accept-button")
                .clickEvent(ClickEvent.runCommand("/" + label("teleportaccept") + " " + sender.getName()))
                .hoverEvent(HoverEvent.showText(core.messages().render(target, "tpa.hover-accept")));
        Component deny = core.messages().render(target, "tpa.deny-button")
                .clickEvent(ClickEvent.runCommand("/" + label("teleportdeny") + " " + sender.getName()))
                .hoverEvent(HoverEvent.showText(core.messages().render(target, "tpa.hover-deny")));
        core.messages().send(target, here ? "tpa.received-here" : "tpa.received",
                Placeholder.unparsed("player", sender.getName()), Placeholder.unparsed("seconds", String.valueOf(seconds)),
                Placeholder.component("accept", accept), Placeholder.component("deny", deny));
        if (profile.settings.alerts()) {
            core.messages().actionBar(target, "tpa.actionbar", Placeholder.unparsed("player", sender.getName()));
        }
        if (profile.settings.sound() && teleports().settings().requestSound()) {
            target.playSound(Sound.sound(org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, Sound.Source.PLAYER, 0.8f, 1.4f));
        }
    }

    /** Moves the right player once a request is accepted. The destination follows the other player during warmup. */
    private void perform(TpaService.Request request, Player sender, Player target) {
        Player moving = request.here() ? target : sender;
        UUID anchorId = request.here() ? sender.getUniqueId() : target.getUniqueId();
        teleports().teleport(moving, () -> {
            Player anchor = Bukkit.getPlayer(anchorId);
            return anchor == null ? null : anchor.getLocation();
        }, "tpa");
    }

    private TpaService.Request pick(List<TpaService.Request> requests, CommandCall call, boolean bySender) throws CommandFailure {
        if (requests.isEmpty()) {
            throw new CommandFailure("tpa.none");
        }
        if (call.size() == 0) {
            return requests.getFirst();
        }
        String name = call.arg(0);
        for (TpaService.Request request : requests) {
            UUID other = bySender ? request.sender() : request.target();
            if (core.players().nameOf(other).equalsIgnoreCase(name)) {
                return request;
            }
        }
        throw new CommandFailure("tpa.none-from", Placeholder.unparsed("player", name));
    }

    void accept(CommandCall call) throws CommandFailure {
        Player player = call.player();
        accept(player, pick(tpa().incoming(player.getUniqueId()), call, true));
    }

    private void accept(Player player, TpaService.Request request) {
        if (!tpa().remove(request)) {
            core.messages().send(player, "tpa.none");
            return;
        }
        Player sender = Bukkit.getPlayer(request.sender());
        if (sender == null) {
            core.messages().send(player, "player.not-online", Placeholder.unparsed("player", core.players().nameOf(request.sender())));
            return;
        }
        core.messages().send(player, "tpa.accepted", Placeholder.unparsed("player", sender.getName()));
        core.messages().send(sender, "tpa.accepted-sender", Placeholder.unparsed("player", player.getName()));
        perform(request, sender, player);
    }

    void deny(CommandCall call) throws CommandFailure {
        Player player = call.player();
        deny(player, pick(tpa().incoming(player.getUniqueId()), call, true));
    }

    private void deny(Player player, TpaService.Request request) {
        if (!tpa().remove(request)) {
            return;
        }
        core.messages().send(player, "tpa.denied", Placeholder.unparsed("player", core.players().nameOf(request.sender())));
        Player sender = Bukkit.getPlayer(request.sender());
        if (sender != null) {
            core.messages().send(sender, "tpa.denied-sender", Placeholder.unparsed("player", player.getName()));
        }
    }

    void cancel(CommandCall call) throws CommandFailure {
        Player player = call.player();
        cancel(player, pick(tpa().outgoing(player.getUniqueId()), call, false));
    }

    private void cancel(Player player, TpaService.Request request) {
        if (!tpa().remove(request)) {
            return;
        }
        core.messages().send(player, "tpa.cancelled", Placeholder.unparsed("player", core.players().nameOf(request.target())));
        Player target = Bukkit.getPlayer(request.target());
        if (target != null) {
            core.messages().send(target, "tpa.cancelled-target", Placeholder.unparsed("player", player.getName()));
        }
    }

    /**
     * Accepts every request that moves another player here. A request that would move this player can only be
     * accepted alone, because one player cannot be teleported to several places at once.
     */
    void acceptAll(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<TpaService.Request> requests = tpa().incoming(player.getUniqueId());
        if (requests.isEmpty()) {
            throw new CommandFailure("tpa.none");
        }
        int accepted = 0;
        for (TpaService.Request request : requests) {
            if (request.here() && requests.size() > 1) {
                continue;
            }
            accept(player, request);
            accepted++;
        }
        call.reply("tpa.accept-all", Placeholder.unparsed("count", String.valueOf(accepted)));
    }

    void denyAll(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<TpaService.Request> requests = tpa().incoming(player.getUniqueId());
        requests.forEach(request -> deny(player, request));
        call.reply("tpa.deny-all", Placeholder.unparsed("count", String.valueOf(requests.size())));
    }

    void cancelAll(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<TpaService.Request> requests = tpa().outgoing(player.getUniqueId());
        requests.forEach(request -> cancel(player, request));
        call.reply("tpa.cancel-all", Placeholder.unparsed("count", String.valueOf(requests.size())));
    }

    void expired(TpaService.Request request) {
        Player sender = Bukkit.getPlayer(request.sender());
        Player target = Bukkit.getPlayer(request.target());
        if (sender != null) {
            core.messages().send(sender, "tpa.expired-sender", Placeholder.unparsed("player", core.players().nameOf(request.target())));
        }
        if (target != null) {
            core.messages().send(target, "tpa.expired-target", Placeholder.unparsed("player", core.players().nameOf(request.sender())));
        }
    }

    // preferences

    private void update(Player player, UnaryOperator<TeleportStore.PlayerSettings> change) {
        tpa().updateSettings(player.getUniqueId(), change);
    }

    private TeleportStore.PlayerSettings settingsOf(Player player) {
        return tpa().profile(player.getUniqueId()).settings;
    }

    void toggle(CommandCall call) throws CommandFailure {
        Player player = call.player();
        update(player, s -> new TeleportStore.PlayerSettings(!s.accepting(), s.autoAccept(), s.sound(), s.alerts()));
        call.reply(settingsOf(player).accepting() ? "tpa.toggled-on" : "tpa.toggled-off");
    }

    void autoAccept(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (call.size() == 0) {
            call.reply("tpa.auto-current", Placeholder.unparsed("mode", settingsOf(player).autoAccept().toLowerCase(Locale.ROOT)));
            return;
        }
        TpaService.AutoAccept mode;
        try {
            mode = TpaService.AutoAccept.valueOf(call.arg(0).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw call.usage();
        }
        update(player, s -> new TeleportStore.PlayerSettings(s.accepting(), mode.name(), s.sound(), s.alerts()));
        call.reply("tpa.auto-set", Placeholder.unparsed("mode", mode.name().toLowerCase(Locale.ROOT)));
    }

    void notifications(CommandCall call) throws CommandFailure {
        Player player = call.player();
        update(player, s -> new TeleportStore.PlayerSettings(s.accepting(), s.autoAccept(), s.sound(), !s.alerts()));
        call.reply(settingsOf(player).alerts() ? "tpa.notify-on" : "tpa.notify-off");
    }

    void sound(CommandCall call) throws CommandFailure {
        Player player = call.player();
        update(player, s -> new TeleportStore.PlayerSettings(s.accepting(), s.autoAccept(), !s.sound(), s.alerts()));
        call.reply(settingsOf(player).sound() ? "tpa.sound-on" : "tpa.sound-off");
    }

    void reset(CommandCall call) throws CommandFailure {
        tpa().resetSettings(call.player().getUniqueId());
        call.reply("tpa.reset");
    }

    void block(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer other = call.known(0);
        if (other.uuid().equals(player.getUniqueId())) {
            throw new CommandFailure("player.self");
        }
        boolean changed = tpa().setListed(player.getUniqueId(), "block", other.uuid(), true);
        TpaService.Request pending = tpa().find(other.uuid(), player.getUniqueId());
        if (pending != null) {
            tpa().remove(pending);
        }
        call.reply(changed ? "tpa.blocked" : "tpa.already-blocked", Placeholder.unparsed("player", other.name()));
    }

    void unblock(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer other = call.known(0);
        boolean changed = tpa().setListed(player.getUniqueId(), "block", other.uuid(), false);
        call.reply(changed ? "tpa.unblocked" : "tpa.not-blocked", Placeholder.unparsed("player", other.name()));
    }

    void blockList(CommandCall call) throws CommandFailure {
        listNames(call, tpa().profile(call.player().getUniqueId()).blocked, "tpa.block-list", "tpa.block-list-empty");
    }

    void allowList(CommandCall call) throws CommandFailure {
        Player player = call.player();
        String action = call.argOr(0, "list").toLowerCase(Locale.ROOT);
        switch (action) {
            case "list", "ls" -> listNames(call, tpa().profile(player.getUniqueId()).allowed, "tpa.allow-list", "tpa.allow-list-empty");
            case "add", "remove", "rm" -> {
                KnownPlayer other = call.known(1);
                boolean add = action.equals("add");
                tpa().setListed(player.getUniqueId(), "allow", other.uuid(), add);
                call.reply(add ? "tpa.allow-added" : "tpa.allow-removed", Placeholder.unparsed("player", other.name()));
            }
            default -> throw call.usage();
        }
    }

    private void listNames(CommandCall call, Set<UUID> ids, String key, String emptyKey) {
        if (ids.isEmpty()) {
            call.reply(emptyKey);
            return;
        }
        List<String> names = ids.stream().map(core.players()::nameOf).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        call.reply(key, Placeholder.unparsed("players", String.join(", ", names)));
    }

    // information

    private String secondsLeft(TpaService.Request request) {
        return String.valueOf(Math.max(0, (request.expires() - System.currentTimeMillis()) / 1000));
    }

    void incoming(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<TpaService.Request> requests = tpa().incoming(player.getUniqueId());
        call.reply("tpa.incoming-header", Placeholder.unparsed("count", String.valueOf(requests.size())));
        for (TpaService.Request request : requests) {
            call.reply(request.here() ? "tpa.entry-in-here" : "tpa.entry-in",
                    Placeholder.unparsed("player", core.players().nameOf(request.sender())),
                    Placeholder.unparsed("seconds", secondsLeft(request)));
        }
    }

    void outgoing(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<TpaService.Request> requests = tpa().outgoing(player.getUniqueId());
        call.reply("tpa.outgoing-header", Placeholder.unparsed("count", String.valueOf(requests.size())));
        for (TpaService.Request request : requests) {
            call.reply(request.here() ? "tpa.entry-out-here" : "tpa.entry-out",
                    Placeholder.unparsed("player", core.players().nameOf(request.target())),
                    Placeholder.unparsed("seconds", secondsLeft(request)));
        }
    }

    private Component onOff(org.bukkit.command.CommandSender viewer, boolean value) {
        return core.messages().render(viewer, value ? "tpa.on" : "tpa.off");
    }

    void status(CommandCall call) throws CommandFailure {
        Player player = call.player();
        TeleportStore.PlayerSettings s = settingsOf(player);
        call.reply("tpa.status",
                Placeholder.component("accepting", onOff(player, s.accepting())),
                Placeholder.unparsed("mode", s.autoAccept().toLowerCase(Locale.ROOT)),
                Placeholder.component("sound", onOff(player, s.sound())),
                Placeholder.component("notify", onOff(player, s.alerts())),
                Placeholder.unparsed("incoming", String.valueOf(tpa().incoming(player.getUniqueId()).size())),
                Placeholder.unparsed("outgoing", String.valueOf(tpa().outgoing(player.getUniqueId()).size())));
    }

    void timeout(CommandCall call) {
        call.reply("tpa.timeout", Placeholder.unparsed("seconds", String.valueOf(teleports().settings().requestTimeout().toSeconds())));
    }

    void warmup(CommandCall call) {
        TeleportSettings s = teleports().settings();
        call.reply("tpa.warmup", Placeholder.unparsed("seconds", String.valueOf(s.warmup().toSeconds())),
                Placeholder.component("move", onOff(call.sender(), s.cancelOnMove())),
                Placeholder.component("damage", onOff(call.sender(), s.cancelOnDamage())));
    }

    void cooldowns(CommandCall call) throws CommandFailure {
        Player player = call.player();
        boolean any = false;
        for (String category : TeleportSettings.CATEGORIES) {
            long seconds = teleports().cooldownSeconds(player.getUniqueId(), category);
            if (seconds > 0) {
                any = true;
                call.reply("tpa.cooldown-entry", Placeholder.unparsed("type", category), Placeholder.unparsed("seconds", String.valueOf(seconds)));
            }
        }
        if (!any) {
            call.reply("tpa.cooldown-none");
        }
    }

    void costs(CommandCall call) {
        for (String category : TeleportSettings.CATEGORIES) {
            call.reply("tpa.cost-entry", Placeholder.unparsed("type", category), Placeholder.unparsed("amount", teleports().costText(category)));
        }
    }

    void limits(CommandCall call) {
        TeleportSettings s = teleports().settings();
        call.reply("tpa.limits", Placeholder.unparsed("outgoing", String.valueOf(s.maxOutgoing())),
                Placeholder.unparsed("incoming", String.valueOf(s.maxIncoming())));
    }

    void safety(CommandCall call) throws CommandFailure {
        Player player = call.player();
        boolean safe = SafeLocations.isSafe(player.getLocation().toBlockLocation().add(0.5, 0, 0.5));
        call.reply(safe ? "tpa.safe-here" : "tpa.unsafe-here",
                Placeholder.unparsed("radius", String.valueOf(teleports().settings().safeSearchRadius())));
    }

    void history(CommandCall call) throws CommandFailure {
        Player player = call.player();
        int page = call.size() > 0 ? call.integer(0, 1, 9999) : 1;
        showHistory(call, player.getUniqueId(), page);
    }

    void audit(CommandCall call) throws CommandFailure {
        KnownPlayer target = call.known(0);
        int page = call.size() > 1 ? call.integer(1, 1, 9999) : 1;
        showHistory(call, target.uuid(), page);
    }

    private void showHistory(CommandCall call, UUID uuid, int page) {
        module.store().history(uuid, (page - 1) * HISTORY_PAGE, HISTORY_PAGE).thenAccept(rows -> core.sync(() -> {
            call.reply("tpa.history-header", Placeholder.unparsed("player", core.players().nameOf(uuid)),
                    Placeholder.unparsed("page", String.valueOf(page)));
            if (rows.isEmpty()) {
                call.reply("tpa.history-empty");
            }
            for (TeleportStore.HistoryEntry row : rows) {
                call.reply("tpa.history-entry", Placeholder.unparsed("time", Times.date(row.time())),
                        Placeholder.unparsed("type", row.category()),
                        Placeholder.unparsed("from", row.fromWorld() + " " + (int) row.fromX() + " " + (int) row.fromY() + " " + (int) row.fromZ()),
                        Placeholder.unparsed("to", row.toWorld() + " " + (int) row.toX() + " " + (int) row.toY() + " " + (int) row.toZ()));
            }
        }));
    }

    void stats(CommandCall call) throws CommandFailure {
        Player player = call.player();
        module.store().stats(player.getUniqueId()).thenAccept(counts -> core.sync(() -> {
            if (counts.isEmpty()) {
                call.reply("tpa.stats-empty");
            }
            counts.forEach((type, count) -> call.reply("tpa.stats-entry", Placeholder.unparsed("type", type),
                    Placeholder.unparsed("count", String.valueOf(count))));
        }));
    }

    void help(CommandCall call) {
        call.reply("tpa.help-header");
        for (CommandSpec spec : core.commands().visibleTo(call.sender())) {
            if (!spec.feature().startsWith(TeleportModule.ID + ".tpa-")) {
                continue;
            }
            call.reply("tpa.help-entry", Placeholder.unparsed("command", "/" + core.commands().settings(spec.id()).shortName()),
                    Placeholder.component("description", core.messages().render(call.sender(), "feature." + spec.feature())));
        }
    }

    // administration

    void forceHere(CommandCall call) throws CommandFailure {
        Player admin = call.player();
        Player target = call.online(0);
        if (target.equals(admin)) {
            throw new CommandFailure("player.self");
        }
        target.teleportAsync(admin.getLocation());
        call.reply("tpa.forced-here", Placeholder.unparsed("player", target.getName()));
    }

    void forceTo(CommandCall call) throws CommandFailure {
        Player admin = call.player();
        Player target = call.online(0);
        if (target.equals(admin)) {
            throw new CommandFailure("player.self");
        }
        admin.teleportAsync(target.getLocation());
        call.reply("tpa.forced-to", Placeholder.unparsed("player", target.getName()));
    }

    void debug(CommandCall call) {
        call.reply("tpa.debug", Placeholder.unparsed("requests", String.valueOf(tpa().pendingCount())),
                Placeholder.unparsed("profiles", String.valueOf(tpa().profilesLoaded().size())));
    }

    void admin(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        boolean reset = call.arg(0).equalsIgnoreCase("reset");
        KnownPlayer target = call.known(reset ? 1 : 0);
        if (reset) {
            tpa().resetSettings(target.uuid());
            call.reply("tpa.admin-reset", Placeholder.unparsed("player", target.name()));
            return;
        }
        TeleportStore.PlayerSettings s = tpa().profile(target.uuid()).settings;
        call.reply("tpa.admin-info", Placeholder.unparsed("player", target.name()),
                Placeholder.component("accepting", onOff(call.sender(), s.accepting())),
                Placeholder.unparsed("mode", s.autoAccept().toLowerCase(Locale.ROOT)),
                Placeholder.unparsed("incoming", String.valueOf(tpa().incoming(target.uuid()).size())),
                Placeholder.unparsed("outgoing", String.valueOf(tpa().outgoing(target.uuid()).size())));
    }

    // menus

    void gui(CommandCall call) throws CommandFailure {
        Player player = call.player();
        openPlayers(player, new ArrayList<>(Bukkit.getOnlinePlayers()), "tpa.gui-title");
    }

    void friendsGui(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Friends friends = core.services().get(Friends.class).orElseThrow(() -> new CommandFailure("tpa.friends-unavailable"));
        List<Player> online = new ArrayList<>();
        for (UUID id : friends.friendsOf(player.getUniqueId())) {
            Player friend = Bukkit.getPlayer(id);
            if (friend != null) {
                online.add(friend);
            }
        }
        openPlayers(player, online, "tpa.friends-title");
    }

    private void openPlayers(Player viewer, List<? extends Player> players, String titleKey) {
        List<Player> visible = players.stream().filter(p -> !p.equals(viewer) && viewer.canSee(p))
                .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER)).map(p -> (Player) p).toList();
        new PagedMenu<>(core.messages(), titleKey, visible, 6, (owner, target) -> new PagedMenu.Entry(
                Heads.of(target, core.messages().render(owner, "tpa.player-name", Placeholder.unparsed("player", target.getName())),
                        core.messages().lines(owner, "tpa.player-lore")),
                (clicker, click) -> {
                    clicker.closeInventory();
                    String command = click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT ? "teleportrequesthere" : "teleportrequest";
                    core.commands().execute(core.commands().spec(command), clicker, label(command), new String[]{target.getName()});
                })).open(viewer, 0);
    }

    void requestsGui(CommandCall call) throws CommandFailure {
        openRequests(call.player());
    }

    void openRequests(Player player) {
        new PagedMenu<>(core.messages(), "tpa.requests-title", tpa().incoming(player.getUniqueId()), 4, (owner, request) -> {
            String name = core.players().nameOf(request.sender());
            return new PagedMenu.Entry(Heads.of(request.sender(), name,
                    core.messages().render(owner, request.here() ? "tpa.request-here-name" : "tpa.request-name", Placeholder.unparsed("player", name)),
                    core.messages().lines(owner, "tpa.request-lore")),
                    (clicker, click) -> {
                        clicker.closeInventory();
                        if (click.isRightClick()) {
                            deny(clicker, request);
                        } else {
                            accept(clicker, request);
                        }
                    });
        }).open(player, 0);
    }

    void settingsDialog(CommandCall call) throws CommandFailure {
        openSettings(call.player());
    }

    void openSettings(Player player) {
        TeleportStore.PlayerSettings s = settingsOf(player);
        List<io.papermc.paper.registry.data.dialog.ActionButton> buttons = new ArrayList<>();
        buttons.add(toggleButton(player, "tpa.settings-accepting", s.accepting(),
                v -> new TeleportStore.PlayerSettings(!v.accepting(), v.autoAccept(), v.sound(), v.alerts())));
        buttons.add(toggleButton(player, "tpa.settings-sound", s.sound(),
                v -> new TeleportStore.PlayerSettings(v.accepting(), v.autoAccept(), !v.sound(), v.alerts())));
        buttons.add(toggleButton(player, "tpa.settings-notify", s.alerts(),
                v -> new TeleportStore.PlayerSettings(v.accepting(), v.autoAccept(), v.sound(), !v.alerts())));
        TpaService.AutoAccept mode = TpaService.parseAutoAccept(s.autoAccept());
        TpaService.AutoAccept next = TpaService.AutoAccept.values()[(mode.ordinal() + 1) % TpaService.AutoAccept.values().length];
        buttons.add(core.dialogs().button(player, core.messages().render(player, "tpa.settings-auto",
                        Placeholder.unparsed("mode", mode.name().toLowerCase(Locale.ROOT))), Component.empty(), p -> {
            update(p, v -> new TeleportStore.PlayerSettings(v.accepting(), next.name(), v.sound(), v.alerts()));
            openSettings(p);
        }));
        core.dialogs().showMenu(player, core.messages().render(player, "tpa.settings-title"), List.of(), buttons, 1);
    }

    private io.papermc.paper.registry.data.dialog.ActionButton toggleButton(Player player, String key, boolean value,
                                                                           UnaryOperator<TeleportStore.PlayerSettings> change) {
        return core.dialogs().button(player, core.messages().render(player, key, Placeholder.component("state", onOff(player, value))),
                Component.empty(), p -> {
                    update(p, change);
                    openSettings(p);
                });
    }
}
