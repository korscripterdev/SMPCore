package team.korscripterdev.smpcore.feature.friends;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Heads;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.Interactions;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class FriendCommands {

    static final String P = "smpcore.friends.";
    private static final String M = FriendModule.ID;

    private final SMPCore core;
    private final FriendModule module;
    private final FriendService service;

    FriendCommands(SMPCore core, FriendModule module, FriendService service) {
        this.core = core;
        this.module = module;
        this.service = service;
    }

    private String label(String commandId) {
        return core.commands().settings(commandId).name();
    }

    private Interactions ui() {
        return core.interactions();
    }

    private String name(UUID uuid) {
        return core.players().byId(uuid).map(KnownPlayer::name).orElse(uuid.toString().substring(0, 8));
    }

    int limit(Player player) {
        return core.permissions().numericLimit(player, P + "limit", module.settings().defaultLimit());
    }

    // requests

    void add(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        if (target.uuid().equals(player.getUniqueId())) {
            throw new CommandFailure("player.self");
        }
        FriendService.Profile own = service.cached(player.getUniqueId());
        if (own != null && own.friends.size() >= limit(player)) {
            throw new CommandFailure("friends.limit", Placeholder.unparsed("limit", String.valueOf(limit(player))));
        }
        if (own != null && own.outgoing.size() >= module.settings().maxOutgoing() && !own.incoming.containsKey(target.uuid())) {
            throw new CommandFailure("friends.too-many-requests", Placeholder.unparsed("limit", String.valueOf(module.settings().maxOutgoing())));
        }
        boolean bypass = call.has(P + "bypass.toggle");
        service.get(target.uuid()).thenAccept(other -> {
            if (!other.settings.accepting() && !bypass && !other.outgoing.containsKey(player.getUniqueId())) {
                core.sync(() -> core.messages().send(player, "friends.not-accepting", Placeholder.unparsed("player", target.name())));
                return;
            }
            long now = System.currentTimeMillis();
            service.store().request(player.getUniqueId(), target.uuid(), now).thenAccept(result -> core.sync(() -> {
                switch (result) {
                    case ALREADY_FRIENDS -> core.messages().send(player, "friends.already", Placeholder.unparsed("player", target.name()));
                    case ALREADY_REQUESTED -> core.messages().send(player, "friends.already-requested", Placeholder.unparsed("player", target.name()));
                    case ACCEPTED -> befriended(player.getUniqueId(), target.uuid(), now);
                    case REQUESTED -> {
                        service.ifCached(player.getUniqueId(), p -> p.outgoing.put(target.uuid(), now));
                        service.ifCached(target.uuid(), p -> p.incoming.put(player.getUniqueId(), now));
                        core.messages().send(player, "friends.request-sent", Placeholder.unparsed("player", target.name()));
                        Player online = Bukkit.getPlayer(target.uuid());
                        if (online != null) {
                            notifyRequest(online, player.getUniqueId(), player.getName(), now);
                        }
                    }
                }
            }));
        });
    }

    /**
     * The request message with Accept and Deny. A request is identified by who sent it and when, so the buttons stop
     * working once it is answered, cancelled or replaced by a newer request; the click runs /friend accept or deny,
     * which checks everything again.
     */
    private void notifyRequest(Player target, UUID sender, String senderName, long created) {
        // Language files installed before the buttons moved to their own line may still contain <accept> <deny>.
        core.messages().send(target, "friends.request-received", Placeholder.unparsed("player", senderName),
                Placeholder.component("accept", Component.empty()), Placeholder.component("deny", Component.empty()));
        UUID targetId = target.getUniqueId();
        ui().sendRow(target, M,
                Button.run(ButtonRole.POSITIVE, "interactive.button.accept", "friend", "accept", senderName)
                        .group(ButtonGroup.REQUESTS).hover("friends.hover-accept")
                        .guard(p -> stillRequested(targetId, sender, created, true)).once(),
                Button.run(ButtonRole.NEGATIVE, "interactive.button.deny", "friend", "deny", senderName)
                        .group(ButtonGroup.REQUESTS).hover("friends.hover-deny")
                        .guard(p -> stillRequested(targetId, sender, created, true)).once());
    }

    /** Whether the request between these players is still the one sent at {@code created}. */
    private boolean stillRequested(UUID owner, UUID other, long created, boolean incoming) {
        FriendService.Profile profile = service.cached(owner);
        if (profile == null) {
            return true;
        }
        Long current = (incoming ? profile.incoming : profile.outgoing).get(other);
        return current != null && current == created;
    }

    /** Main thread, after the database made two players friends. */
    private void befriended(UUID a, UUID b, long now) {
        service.ifCached(a, p -> {
            p.friends.put(b, new FriendStore.Friendship(b, now, false));
            p.incoming.remove(b);
            p.outgoing.remove(b);
        });
        service.ifCached(b, p -> {
            p.friends.put(a, new FriendStore.Friendship(a, now, false));
            p.incoming.remove(a);
            p.outgoing.remove(a);
        });
        Player pa = Bukkit.getPlayer(a);
        Player pb = Bukkit.getPlayer(b);
        if (pa != null) {
            core.messages().send(pa, "friends.now-friends", Placeholder.unparsed("player", name(b)));
        }
        if (pb != null) {
            core.messages().send(pb, "friends.now-friends", Placeholder.unparsed("player", name(a)));
        }
    }

    void accept(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer sender = call.known(0);
        FriendService.Profile own = service.cached(player.getUniqueId());
        if (own != null && own.friends.size() >= limit(player)) {
            throw new CommandFailure("friends.limit", Placeholder.unparsed("limit", String.valueOf(limit(player))));
        }
        long now = System.currentTimeMillis();
        service.store().accept(player.getUniqueId(), sender.uuid(), now).thenAccept(accepted -> core.sync(() -> {
            if (accepted) {
                befriended(player.getUniqueId(), sender.uuid(), now);
            } else {
                ui().send(player, M, "friends.no-request", new TagResolver[]{Placeholder.unparsed("player", sender.name())}, requestsButton());
            }
        }));
    }

    void deny(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer sender = call.known(0);
        service.store().deleteRequest(sender.uuid(), player.getUniqueId()).thenAccept(removed -> core.sync(() -> {
            if (!removed) {
                ui().send(player, M, "friends.no-request", new TagResolver[]{Placeholder.unparsed("player", sender.name())}, requestsButton());
                return;
            }
            service.ifCached(player.getUniqueId(), p -> p.incoming.remove(sender.uuid()));
            service.ifCached(sender.uuid(), p -> p.outgoing.remove(player.getUniqueId()));
            core.messages().send(player, "friends.denied", Placeholder.unparsed("player", sender.name()));
        }));
    }

    void cancel(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        service.store().deleteRequest(player.getUniqueId(), target.uuid()).thenAccept(removed -> core.sync(() -> {
            if (!removed) {
                core.messages().send(player, "friends.no-outgoing", Placeholder.unparsed("player", target.name()));
                return;
            }
            service.ifCached(player.getUniqueId(), p -> p.outgoing.remove(target.uuid()));
            service.ifCached(target.uuid(), p -> p.incoming.remove(player.getUniqueId()));
            core.messages().send(player, "friends.cancelled", Placeholder.unparsed("player", target.name()));
        }));
    }

    void remove(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        if (!ui().confirmed(call, M, "friends.confirm-remove", Placeholder.unparsed("player", target.name()))) {
            return;
        }
        remove(player, target.uuid());
    }

    private Button requestsButton() {
        return Button.run(ButtonRole.INFO, "interactive.button.requests", "friend", "requests")
                .group(ButtonGroup.FOLLOW_UPS).hover("friends.hover-requests");
    }

    private void remove(Player player, UUID friend) {
        String friendName = name(friend);
        service.store().remove(player.getUniqueId(), friend).thenAccept(removed -> core.sync(() -> {
            if (!removed) {
                ui().send(player, M, "friends.not-friends", new TagResolver[]{Placeholder.unparsed("player", friendName)},
                        Button.run(ButtonRole.INFO, "interactive.button.view-list", "friends").group(ButtonGroup.FOLLOW_UPS)
                                .hover("friends.hover-list"));
                return;
            }
            service.ifCached(player.getUniqueId(), p -> p.friends.remove(friend));
            service.ifCached(friend, p -> p.friends.remove(player.getUniqueId()));
            core.messages().send(player, "friends.removed", Placeholder.unparsed("player", friendName));
        }));
    }

    void requests(CommandCall call) throws CommandFailure {
        Player player = call.player();
        service.get(player.getUniqueId()).thenAccept(profile -> core.sync(() -> {
            if (profile.incoming.isEmpty() && profile.outgoing.isEmpty()) {
                core.messages().send(player, "friends.requests-empty");
                return;
            }
            for (Map.Entry<UUID, Long> entry : sorted(profile.incoming)) {
                notifyRequest(player, entry.getKey(), name(entry.getKey()), entry.getValue());
            }
            UUID owner = player.getUniqueId();
            for (Map.Entry<UUID, Long> entry : sorted(profile.outgoing)) {
                String other = name(entry.getKey());
                long created = entry.getValue();
                ui().sendLine(player, M, core.messages().render(player, "friends.outgoing-line", Placeholder.unparsed("player", other),
                                Placeholder.unparsed("date", Times.date(created))),
                        Button.run(ButtonRole.NEGATIVE, "interactive.button.cancel-request", "friend", "cancel", other)
                                .group(ButtonGroup.REQUESTS).hover("friends.hover-cancel")
                                .guard(p -> stillRequested(owner, entry.getKey(), created, false)).once());
            }
        }));
    }

    private static List<Map.Entry<UUID, Long>> sorted(Map<UUID, Long> map) {
        return map.entrySet().stream().sorted(Map.Entry.comparingByValue()).toList();
    }

    void favourite(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        toggleFavourite(player, target.uuid());
    }

    private void toggleFavourite(Player player, UUID friend) {
        FriendService.Profile profile = service.cached(player.getUniqueId());
        FriendStore.Friendship friendship = profile == null ? null : profile.friends.get(friend);
        if (friendship == null) {
            core.messages().send(player, "friends.not-friends", Placeholder.unparsed("player", name(friend)));
            return;
        }
        boolean value = !friendship.favourite();
        profile.friends.put(friend, new FriendStore.Friendship(friend, friendship.since(), value));
        service.store().favourite(player.getUniqueId(), friend, value);
        core.messages().send(player, value ? "friends.favourite-on" : "friends.favourite-off", Placeholder.unparsed("player", name(friend)));
    }

    void toggleRequests(CommandCall call) throws CommandFailure {
        Player player = call.player();
        FriendService.Profile profile = service.cached(player.getUniqueId());
        if (profile == null) {
            throw new CommandFailure("friends.loading");
        }
        FriendStore.Settings settings = new FriendStore.Settings(!profile.settings.accepting(), profile.settings.notices());
        profile.settings = settings;
        service.store().saveSettings(player.getUniqueId(), settings);
        call.reply(settings.accepting() ? "friends.accepting-on" : "friends.accepting-off");
    }

    void toggleNotify(CommandCall call) throws CommandFailure {
        Player player = call.player();
        FriendService.Profile profile = service.cached(player.getUniqueId());
        if (profile == null) {
            throw new CommandFailure("friends.loading");
        }
        FriendStore.Settings settings = new FriendStore.Settings(profile.settings.accepting(), !profile.settings.notices());
        profile.settings = settings;
        service.store().saveSettings(player.getUniqueId(), settings);
        call.reply(settings.notices() ? "friends.notify-on" : "friends.notify-off");
    }

    void chat(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        FriendService.Profile profile = service.cached(player.getUniqueId());
        if (profile == null) {
            throw new CommandFailure("friends.loading");
        }
        Component message = Component.text(call.joinFrom(0));
        int delivered = 0;
        for (UUID friend : profile.friends.keySet()) {
            Player online = Bukkit.getPlayer(friend);
            if (online != null && player.canSee(online)) {
                core.messages().send(online, "friends.chat", Placeholder.unparsed("player", player.getName()), Placeholder.component("message", message));
                delivered++;
            }
        }
        if (delivered == 0) {
            throw new CommandFailure("friends.nobody-online");
        }
        core.messages().send(player, "friends.chat", Placeholder.unparsed("player", player.getName()), Placeholder.component("message", message));
    }

    // join and quit

    void joined(Player player) {
        service.load(player.getUniqueId()).thenAccept(profile -> core.sync(() -> {
            if (!player.isOnline()) {
                return;
            }
            int online = 0;
            for (UUID friend : profile.friends.keySet()) {
                Player other = Bukkit.getPlayer(friend);
                if (other == null) {
                    continue;
                }
                online++;
                FriendService.Profile otherProfile = service.cached(friend);
                if (module.settings().joinNotices() && other.canSee(player) && (otherProfile == null || otherProfile.settings.notices())) {
                    core.messages().send(other, "friends.joined", Placeholder.unparsed("player", player.getName()));
                }
            }
            if (!profile.incoming.isEmpty()) {
                ui().send(player, M, "friends.pending", new TagResolver[]{Placeholder.unparsed("count", String.valueOf(profile.incoming.size()))},
                        requestsButton().group(ButtonGroup.REQUESTS));
            }
            if (module.settings().loginSummary() && !profile.friends.isEmpty()) {
                core.messages().send(player, "friends.summary", Placeholder.unparsed("online", String.valueOf(online)),
                        Placeholder.unparsed("count", String.valueOf(profile.friends.size())));
            }
        }));
    }

    void left(Player player) {
        FriendService.Profile profile = service.cached(player.getUniqueId());
        if (profile != null && module.settings().joinNotices()) {
            for (UUID friend : profile.friends.keySet()) {
                Player other = Bukkit.getPlayer(friend);
                FriendService.Profile otherProfile = service.cached(friend);
                if (other != null && other.canSee(player) && (otherProfile == null || otherProfile.settings.notices())) {
                    core.messages().send(other, "friends.left", Placeholder.unparsed("player", player.getName()));
                }
            }
        }
        service.unload(player.getUniqueId());
    }

    // menu

    void openList(Player viewer, int page) {
        service.get(viewer.getUniqueId()).thenAccept(profile -> core.sync(() -> {
            List<FriendStore.Friendship> friends = new ArrayList<>(profile.friends.values());
            friends.sort(Comparator.comparing((FriendStore.Friendship f) -> !f.favourite())
                    .thenComparing(f -> Bukkit.getPlayer(f.friend()) == null)
                    .thenComparing(f -> name(f.friend()), String.CASE_INSENSITIVE_ORDER));
            new PagedMenu<>(core.messages(), "friends.menu-title", friends, 6, (v, friendship) -> {
                UUID friend = friendship.friend();
                Player online = Bukkit.getPlayer(friend);
                boolean visible = online != null && v.canSee(online);
                long lastSeen = core.players().byId(friend).map(KnownPlayer::lastSeen).orElse(0L);
                Component status = visible ? core.messages().render(v, "friends.state-online")
                        : core.messages().render(v, "friends.state-offline", Placeholder.unparsed("date", lastSeen == 0 ? "-" : Times.date(lastSeen)));
                return new PagedMenu.Entry(Heads.of(friend, name(friend),
                        core.messages().render(v, friendship.favourite() ? "friends.item-favourite" : "friends.item", Placeholder.unparsed("player", name(friend))),
                        core.messages().lines(v, "friends.item-lore", Placeholder.component("status", status),
                                Placeholder.unparsed("since", Times.date(friendship.since())))),
                        (clicker, click) -> {
                            clicker.closeInventory();
                            openOptions(clicker, friend);
                        });
            }).open(viewer, page);
        }));
    }

    private void openOptions(Player player, UUID friend) {
        String friendName = name(friend);
        Player online = Bukkit.getPlayer(friend);
        List<ActionButton> buttons = new ArrayList<>();
        if (online != null && player.canSee(online)) {
            addCommandButton(buttons, player, "friends.option-message", "message", null, friendName);
            addCommandButton(buttons, player, "friends.option-teleport", "teleportrequest", new String[]{friendName}, friendName);
        }
        buttons.add(core.dialogs().button(player, core.messages().render(player, "friends.option-favourite"), Component.empty(),
                p -> toggleFavourite(p, friend)));
        buttons.add(core.dialogs().button(player, core.messages().render(player, "friends.option-remove"), Component.empty(),
                p -> core.dialogs().confirm(p, core.messages().render(p, "friends.option-remove"),
                        List.of(core.messages().render(p, "friends.confirm-remove", Placeholder.unparsed("player", friendName))),
                        q -> remove(q, friend))));
        core.dialogs().showMenu(player, core.messages().render(player, "friends.item", Placeholder.unparsed("player", friendName)),
                List.of(), buttons, 2);
    }

    /**
     * A button that runs another module's command, shown only when that command exists and the player may use it.
     * With {@code args == null} the button asks for a message first and passes it after the friend's name.
     */
    private void addCommandButton(List<ActionButton> buttons, Player player, String labelKey, String commandId, String[] args, String friendName) {
        CommandSpec spec = core.commands().spec(commandId);
        if (spec == null || !core.commands().canSee(player, spec)) {
            return;
        }
        buttons.add(core.dialogs().button(player, core.messages().render(player, labelKey), Component.empty(), p -> {
            if (args != null) {
                core.commands().execute(spec, p, label(commandId), args);
                return;
            }
            core.dialogs().textInput(p, core.messages().render(p, labelKey), core.messages().render(p, "friends.message-label"), "", 256,
                    text -> core.commands().execute(spec, p, label(commandId), (friendName + " " + text).split(" ")));
        }));
    }
}
