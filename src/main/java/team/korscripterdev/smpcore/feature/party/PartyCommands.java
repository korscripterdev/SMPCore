package team.korscripterdev.smpcore.feature.party;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.api.teleport.Teleports;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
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
import java.util.List;
import java.util.UUID;

final class PartyCommands {

    static final String P = "smpcore.party.";
    private static final String M = PartyModule.ID;

    private final SMPCore core;
    private final PartyModule module;
    private final PartyService service;

    PartyCommands(SMPCore core, PartyModule module, PartyService service) {
        this.core = core;
        this.module = module;
        this.service = service;
    }

    private PartySettings settings() {
        return module.settings();
    }

    private String name(UUID uuid) {
        return core.players().byId(uuid).map(KnownPlayer::name).orElse(uuid.toString().substring(0, 8));
    }

    private static boolean online(UUID uuid) {
        return Bukkit.getPlayer(uuid) != null;
    }

    private static TagResolver player(String name) {
        return Placeholder.unparsed("player", name);
    }

    /** Party size the leader's permissions allow; the default while the leader is offline. */
    int limit(UUID leader) {
        Player player = Bukkit.getPlayer(leader);
        return player == null ? settings().defaultSize() : core.permissions().numericLimit(player, P + "size", settings().defaultSize());
    }

    private PartyService.Party own(Player player) throws CommandFailure {
        PartyService.Party party = service.of(player.getUniqueId());
        if (party == null) {
            throw new CommandFailure("party.not-in-party");
        }
        return party;
    }

    private PartyService.Party led(Player player) throws CommandFailure {
        PartyService.Party party = own(player);
        if (!party.leader.equals(player.getUniqueId())) {
            throw new CommandFailure("party.not-leader");
        }
        return party;
    }

    private CommandFailure failure(PartyService.Result result, String targetName, UUID leader) {
        return switch (result) {
            case ALREADY_IN_PARTY -> new CommandFailure("party.already-in-party");
            case TARGET_IN_PARTY -> new CommandFailure("party.target-in-party", player(targetName));
            case NOT_IN_PARTY -> new CommandFailure("party.not-in-party");
            case NOT_LEADER -> new CommandFailure("party.not-leader");
            case FULL -> new CommandFailure("party.full", Placeholder.unparsed("limit", String.valueOf(limit(leader))));
            case ALREADY_INVITED -> new CommandFailure("party.already-invited", player(targetName));
            case NO_INVITE -> new CommandFailure("party.no-invite", player(targetName));
            case NOT_MEMBER -> new CommandFailure("party.not-member", player(targetName));
            case SELF -> new CommandFailure("player.self");
            case CLOSED -> new CommandFailure("party.not-open", player(targetName));
            case OK -> new CommandFailure("party.not-in-party");
        };
    }

    /** Sends a message to every member who is online. */
    void announce(PartyService.Party party, String key, TagResolver... resolvers) {
        for (UUID member : party.members) {
            Player online = Bukkit.getPlayer(member);
            if (online != null) {
                core.messages().send(online, key, resolvers);
            }
        }
    }

    // forming a party

    void create(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (service.create(player.getUniqueId(), System.currentTimeMillis(), settings().friendlyFire()) == null) {
            throw new CommandFailure("party.already-in-party");
        }
        call.reply("party.created");
    }

    void invite(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Player target = call.online(0);
        if (!player.canSee(target)) {
            throw new CommandFailure("party.not-online", player(call.arg(0)));
        }
        if (service.of(player.getUniqueId()) == null) {
            if (!settings().autoCreate() || !core.features().isActive(M + ".auto-create")) {
                throw new CommandFailure("party.not-in-party");
            }
            if (target.getUniqueId().equals(player.getUniqueId())) {
                throw new CommandFailure("player.self");
            }
            if (service.of(target.getUniqueId()) != null) {
                throw new CommandFailure("party.target-in-party", player(target.getName()));
            }
            service.create(player.getUniqueId(), System.currentTimeMillis(), settings().friendlyFire());
            call.reply("party.created");
        }
        PartyService.Party party = service.of(player.getUniqueId());
        long now = System.currentTimeMillis();
        PartyService.Result result = service.invite(player.getUniqueId(), target.getUniqueId(), now,
                now + settings().inviteExpiry().toMillis(), limit(party.leader), settings().membersMayInvite());
        if (result != PartyService.Result.OK) {
            throw failure(result, target.getName(), party.leader);
        }
        call.reply("party.invite-sent", player(target.getName()));
        notifyInvite(target, player.getUniqueId(), player.getName(), party);
    }

    private void notifyInvite(Player target, UUID inviter, String inviterName, PartyService.Party party) {
        core.messages().send(target, "party.invite-received", player(inviterName),
                Placeholder.unparsed("size", String.valueOf(party.size())));
        UUID targetId = target.getUniqueId();
        ui().sendRow(target, M,
                Button.run(ButtonRole.POSITIVE, "interactive.button.accept", "party", "accept", inviterName)
                        .group(ButtonGroup.REQUESTS).hover("party.hover-accept")
                        .guard(p -> stillInvited(targetId, inviter)).once(),
                Button.run(ButtonRole.NEGATIVE, "interactive.button.deny", "party", "deny", inviterName)
                        .group(ButtonGroup.REQUESTS).hover("party.hover-deny")
                        .guard(p -> stillInvited(targetId, inviter)).once());
    }

    private boolean stillInvited(UUID target, UUID inviter) {
        return service.findInvite(target, inviter, System.currentTimeMillis()) != null;
    }

    private Interactions ui() {
        return core.interactions();
    }

    void accept(CommandCall call) throws CommandFailure {
        Player player = call.player();
        long now = System.currentTimeMillis();
        KnownPlayer from = call.size() > 0 ? call.known(0) : null;
        PartyService.Invite invite = service.findInvite(player.getUniqueId(), from == null ? null : from.uuid(), now);
        if (invite == null) {
            throw from == null ? new CommandFailure("party.no-invites") : new CommandFailure("party.no-invite", player(from.name()));
        }
        PartyService.Party party = invite.party();
        PartyService.Result result = service.accept(player.getUniqueId(), invite, now, limit(party.leader));
        if (result != PartyService.Result.OK) {
            throw failure(result, name(invite.inviter()), party.leader);
        }
        joined(player, party);
    }

    private void joined(Player player, PartyService.Party party) {
        for (UUID member : party.members) {
            Player online = Bukkit.getPlayer(member);
            if (online != null && !online.equals(player)) {
                core.messages().send(online, "party.joined", player(player.getName()));
            }
        }
        core.messages().send(player, "party.you-joined", player(name(party.leader)));
    }

    void deny(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer from = call.size() > 0 ? call.known(0) : null;
        PartyService.Invite invite = service.findInvite(player.getUniqueId(), from == null ? null : from.uuid(), System.currentTimeMillis());
        if (invite == null || !service.deny(player.getUniqueId(), invite)) {
            throw from == null ? new CommandFailure("party.no-invites") : new CommandFailure("party.no-invite", player(from.name()));
        }
        call.reply("party.denied", player(name(invite.inviter())));
        Player inviter = Bukkit.getPlayer(invite.inviter());
        if (inviter != null) {
            core.messages().send(inviter, "party.invite-declined", player(player.getName()));
        }
    }

    void join(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        PartyService.Party party = service.of(target.uuid());
        if (party == null) {
            throw new CommandFailure("party.target-no-party", player(target.name()));
        }
        PartyService.Result result = service.join(player.getUniqueId(), target.uuid(), System.currentTimeMillis(), limit(party.leader));
        if (result != PartyService.Result.OK) {
            throw failure(result, target.name(), party.leader);
        }
        joined(player, party);
    }

    // leaving

    void leave(CommandCall call) throws CommandFailure {
        Player player = call.player();
        PartyService.Leave leave = service.leave(player.getUniqueId(), PartyCommands::online);
        if (leave == null) {
            throw new CommandFailure("party.not-in-party");
        }
        call.reply("party.you-left");
        left(leave, "party.left");
    }

    /** Tells the members who stayed that someone left and who leads now. */
    void left(PartyService.Leave leave, String key) {
        if (leave.disbanded()) {
            return;
        }
        announce(leave.party(), key, player(name(leave.player())));
        if (leave.newLeader() != null) {
            announce(leave.party(), "party.new-leader", player(name(leave.newLeader())));
        }
    }

    void kick(CommandCall call) throws CommandFailure {
        Player player = call.player();
        PartyService.Party party = led(player);
        KnownPlayer target = call.known(0);
        if (!party.contains(target.uuid())) {
            throw failure(target.uuid().equals(player.getUniqueId()) ? PartyService.Result.SELF : PartyService.Result.NOT_MEMBER,
                    target.name(), party.leader);
        }
        if (!ui().confirmed(call, M, "party.confirm-kick", player(target.name()))) {
            return;
        }
        kick(player, target.uuid());
    }

    private void kick(Player leader, UUID target) {
        PartyService.Party party = service.of(leader.getUniqueId());
        PartyService.Result result = service.kick(leader.getUniqueId(), target);
        if (result != PartyService.Result.OK) {
            CommandFailure failure = failure(result, name(target), leader.getUniqueId());
            core.messages().send(leader, failure.key(), failure.resolvers());
            return;
        }
        announce(party, "party.kicked", player(name(target)));
        Player online = Bukkit.getPlayer(target);
        if (online != null) {
            core.messages().send(online, "party.you-kicked");
        }
    }

    void leader(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        promote(player, target.uuid());
    }

    private void promote(Player player, UUID target) throws CommandFailure {
        PartyService.Party party = led(player);
        PartyService.Result result = service.transfer(player.getUniqueId(), target);
        if (result != PartyService.Result.OK) {
            throw failure(result, name(target), party.leader);
        }
        announce(party, "party.new-leader", player(name(target)));
    }

    void disband(CommandCall call) throws CommandFailure {
        UUID subject;
        if (call.size() > 0) {
            call.require(P + "admin.disband");
            KnownPlayer target = call.known(0);
            if (service.of(target.uuid()) == null) {
                throw new CommandFailure("party.target-no-party", player(target.name()));
            }
            subject = target.uuid();
        } else {
            Player player = call.player();
            led(player);
            subject = player.getUniqueId();
        }
        if (!ui().confirmed(call, M, "party.confirm-disband")) {
            return;
        }
        disband(call.sender(), subject);
    }

    private void disband(CommandSender sender, UUID member) {
        List<UUID> members = service.disband(member);
        if (members == null) {
            core.messages().send(sender, "party.not-in-party");
            return;
        }
        for (UUID id : members) {
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                core.messages().send(online, "party.disbanded");
            }
        }
        if (!(sender instanceof Player player && members.contains(player.getUniqueId()))) {
            core.messages().send(sender, "party.disbanded");
        }
    }

    // settings of a party

    void friendlyFire(CommandCall call) throws CommandFailure {
        PartyService.Party party = led(call.player());
        party.friendlyFire = !party.friendlyFire;
        announce(party, party.friendlyFire ? "party.friendly-fire-on" : "party.friendly-fire-off");
    }

    void open(CommandCall call) throws CommandFailure {
        PartyService.Party party = led(call.player());
        party.open = !party.open;
        announce(party, party.open ? "party.open-on" : "party.open-off");
    }

    // information

    void info(CommandCall call) throws CommandFailure {
        PartyService.Party party;
        if (call.size() > 0) {
            KnownPlayer target = call.known(0);
            if (!(call.sender() instanceof Player self && self.getUniqueId().equals(target.uuid()))) {
                call.require(P + "info.others");
            }
            party = service.of(target.uuid());
            if (party == null) {
                throw new CommandFailure("party.target-no-party", player(target.name()));
            }
        } else {
            party = own(call.player());
        }
        CommandSender viewer = call.sender();
        List<Component> names = new ArrayList<>();
        int online = 0;
        for (UUID member : party.members) {
            Player player = Bukkit.getPlayer(member);
            boolean visible = player != null && (!(viewer instanceof Player v) || v.canSee(player));
            online += visible ? 1 : 0;
            names.add(core.messages().render(viewer, visible ? "party.member-online" : "party.member-offline", player(name(member))));
        }
        core.messages().send(viewer, "party.info-header", Placeholder.unparsed("leader", name(party.leader)),
                Placeholder.unparsed("size", String.valueOf(party.size())), Placeholder.unparsed("limit", limitText(party.leader)),
                Placeholder.unparsed("online", String.valueOf(online)));
        core.messages().send(viewer, "party.info-members",
                Placeholder.component("members", Component.join(JoinConfiguration.commas(true), names)));
        core.messages().send(viewer, "party.info-settings",
                Placeholder.component("friendly_fire", core.messages().render(viewer, party.friendlyFire ? "party.word-on" : "party.word-off")),
                Placeholder.component("open", core.messages().render(viewer, party.open ? "party.word-on" : "party.word-off")));
    }

    private String limitText(UUID leader) {
        int limit = limit(leader);
        return limit == Integer.MAX_VALUE ? "∞" : String.valueOf(limit);
    }

    // chat and teleport

    void chat(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        PartyService.Party party = own(player);
        Component message = Component.text(call.joinFrom(0));
        int delivered = 0;
        for (UUID member : party.members) {
            Player online = Bukkit.getPlayer(member);
            if (online != null && !online.equals(player)) {
                core.messages().send(online, "party.chat", player(player.getName()), Placeholder.component("message", message));
                delivered++;
            }
        }
        if (delivered == 0) {
            throw new CommandFailure("party.nobody-online");
        }
        core.messages().send(player, "party.chat", player(player.getName()), Placeholder.component("message", message));
    }

    void teleport(CommandCall call) throws CommandFailure {
        Player player = call.player();
        PartyService.Party party = own(player);
        UUID target = party.leader;
        String targetName = name(target);
        if (call.size() > 0) {
            KnownPlayer known = call.known(0);
            target = known.uuid();
            targetName = known.name();
            if (!party.contains(target)) {
                throw new CommandFailure("party.not-member", player(targetName));
            }
        }
        if (target.equals(player.getUniqueId())) {
            throw new CommandFailure("player.self");
        }
        teleport(player, target, targetName);
    }

    private void teleport(Player player, UUID target, String targetName) throws CommandFailure {
        Player online = Bukkit.getPlayer(target);
        if (online == null || !player.canSee(online)) {
            throw new CommandFailure("party.not-online", player(targetName));
        }
        Teleports teleports = core.services().get(Teleports.class)
                .orElseThrow(() -> new CommandFailure("party.teleport-unavailable"));
        teleports.teleport(player, online.getLocation(), "party");
    }

    // join and quit

    void joinedServer(Player player) {
        service.cameOnline(player.getUniqueId());
        PartyService.Party party = service.of(player.getUniqueId());
        if (party != null && settings().rejoinSummary()) {
            int online = (int) party.members.stream().filter(PartyCommands::online).count();
            core.messages().send(player, "party.rejoined", Placeholder.unparsed("leader", name(party.leader)),
                    Placeholder.unparsed("online", String.valueOf(online)), Placeholder.unparsed("size", String.valueOf(party.size())));
        }
    }

    void leftServer(Player player) {
        service.wentOffline(player.getUniqueId(), System.currentTimeMillis());
    }

    /** Every few seconds: members offline past the grace time leave, expired invitations go. */
    void sweep() {
        long now = System.currentTimeMillis();
        long grace = settings().offlineGrace().toMillis();
        for (PartyService.Leave leave : service.removeOffline(now, grace, uuid -> Bukkit.getPlayer(uuid) != null)) {
            left(leave, "party.left-offline");
        }
        service.pruneInvites(now);
    }

    // menu

    void openList(Player viewer, int page) {
        PartyService.Party party = service.of(viewer.getUniqueId());
        if (party == null) {
            core.messages().send(viewer, "party.no-party-hint",
                    Placeholder.unparsed("command", "/" + core.commands().settings("party").name() + " invite"));
            return;
        }
        List<UUID> members = party.members;
        new PagedMenu<>(core.messages(), "party.menu-title", members, 6, (v, member) -> {
            Player online = Bukkit.getPlayer(member);
            boolean visible = online != null && v.canSee(online);
            long since = party.joined.getOrDefault(member, party.created);
            Component status = core.messages().render(v, visible ? "party.state-online" : "party.state-offline");
            return new PagedMenu.Entry(Heads.of(member, name(member),
                    core.messages().render(v, member.equals(party.leader) ? "party.item-leader" : "party.item", player(name(member))),
                    core.messages().lines(v, "party.item-lore", Placeholder.component("status", status),
                            Placeholder.unparsed("since", Times.date(since)))),
                    (clicker, click) -> {
                        clicker.closeInventory();
                        openOptions(clicker, member);
                    });
        }).open(viewer, page);
    }

    private void openOptions(Player player, UUID member) {
        PartyService.Party party = service.of(player.getUniqueId());
        if (party == null || !party.contains(member)) {
            return;
        }
        String memberName = name(member);
        boolean leader = party.leader.equals(player.getUniqueId());
        List<ActionButton> buttons = new ArrayList<>();
        if (member.equals(player.getUniqueId())) {
            buttons.add(core.dialogs().button(player, core.messages().render(player, "party.option-leave"), Component.empty(), p -> {
                PartyService.Leave leave = service.leave(p.getUniqueId(), PartyCommands::online);
                if (leave != null) {
                    core.messages().send(p, "party.you-left");
                    left(leave, "party.left");
                }
            }));
        } else {
            if (core.features().isActive(M + ".teleport") && core.permissions().has(player, P + "teleport")) {
                buttons.add(core.dialogs().button(player, core.messages().render(player, "party.option-teleport"), Component.empty(), p -> {
                    try {
                        teleport(p, member, memberName);
                    } catch (CommandFailure failure) {
                        core.messages().send(p, failure.key(), failure.resolvers());
                    }
                }));
            }
            if (leader) {
                buttons.add(core.dialogs().button(player, core.messages().render(player, "party.option-leader"), Component.empty(), p -> {
                    try {
                        promote(p, member);
                    } catch (CommandFailure failure) {
                        core.messages().send(p, failure.key(), failure.resolvers());
                    }
                }));
                buttons.add(core.dialogs().button(player, core.messages().render(player, "party.option-kick"), Component.empty(),
                        p -> core.dialogs().confirm(p, core.messages().render(p, "party.option-kick"),
                                List.of(core.messages().render(p, "party.confirm-kick", player(memberName))), q -> kick(q, member))));
            }
        }
        if (buttons.isEmpty()) {
            return;
        }
        core.dialogs().showMenu(player, core.messages().render(player, "party.item", player(memberName)), List.of(), buttons, 1);
    }
}
