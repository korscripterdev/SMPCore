package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Items;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.player.KnownPlayer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

final class ChatCommands {

    static final String P = ChatService.P;
    /** Words that cannot be channel names because /channel uses them as subcommands. */
    static final Set<String> RESERVED = Set.of("create", "c", "delete", "del", "join", "j", "leave", "lv", "list", "ls",
            "info", "i", "password", "pw", "color", "col", "say", "s");

    private final SMPCore core;
    private final ChatModule module;
    private final ChatService service;

    ChatCommands(SMPCore core, ChatModule module, ChatService service) {
        this.core = core;
        this.module = module;
        this.service = service;
    }

    // channels

    /** /channel <channel> switches the focused channel, /channel <channel> <message> sends one message there. */
    void focusOrSay(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (call.size() == 0) {
            openChannels(player, 0);
            return;
        }
        ChatChannel channel = usable(call, player, call.arg(0));
        if (call.size() == 1) {
            focus(player, channel);
            return;
        }
        ChatService.Profile profile = service.profile(player.getUniqueId());
        String text = call.joinFrom(1);
        if (text.startsWith("/")) {
            throw new CommandFailure("chat.say-command");
        }
        // The listener takes this override for the next message only, whichever thread the chat event runs on.
        profile.nextChannel = channel.key();
        player.chat(text);
    }

    void focus(Player player, ChatChannel channel) {
        ChatService.Profile profile = service.profile(player.getUniqueId());
        profile.active = channel.key();
        if (!service.hears(player, channel)) {
            profile.membership.put(channel.key(), true);
            module.store().setMember(player.getUniqueId(), channel.key(), true);
        }
        service.save(profile);
        core.messages().send(player, "chat.focused", Placeholder.component("channel", name(channel)));
    }

    private ChatChannel usable(CommandCall call, Player player, String id) throws CommandFailure {
        ChatChannel channel = service.channel(id);
        if (channel == null || !service.canUse(player, channel)) {
            throw new CommandFailure("chat.unknown-channel", Placeholder.unparsed("channel", id));
        }
        if (channel.custom() && !service.hears(player, channel) && !call.has(P + "channel.admin")) {
            throw new CommandFailure("chat.not-member", Placeholder.unparsed("channel", channel.id()));
        }
        return channel;
    }

    void create(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        ChatSettings settings = module.settings();
        if (!settings.customChannels()) {
            throw new CommandFailure("chat.custom-disabled");
        }
        String id = call.arg(0).toLowerCase(Locale.ROOT);
        if (!ChatSettings.CHANNEL_ID.matcher(id).matches() || RESERVED.contains(id)) {
            throw new CommandFailure("chat.invalid-channel-name", Placeholder.unparsed("channel", call.arg(0)));
        }
        if (service.channel(id) != null) {
            throw new CommandFailure("chat.channel-exists", Placeholder.unparsed("channel", id));
        }
        int limit = core.permissions().numericLimit(player, P + "channel.limit", settings.customChannelLimit());
        if (service.ownedBy(player.getUniqueId()) >= limit) {
            throw new CommandFailure("chat.channel-limit", Placeholder.unparsed("limit", String.valueOf(limit)));
        }
        String password = call.size() >= 2 ? ChatChannel.hash(id, call.arg(1)) : null;
        ChatChannel channel = new ChatChannel(id, id.substring(0, 1).toUpperCase(Locale.ROOT), settings.customColor(), settings.format(),
                "", settings.customRange(), false, false, true, password, player.getUniqueId(), true);
        service.putCustom(channel);
        focus(player, channel);
        core.messages().send(player, password == null ? "chat.channel-created" : "chat.channel-created-password",
                Placeholder.component("channel", name(channel)));
    }

    void delete(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        ChatChannel channel = owned(call, player, call.arg(0));
        service.removeCustom(channel);
        if (!player.getUniqueId().equals(channel.owner())) {
            core.audit().log(LogCategory.ADMINISTRATION, player.getName(), "delete chat channel", channel.id());
        }
        core.messages().send(player, "chat.channel-deleted", Placeholder.unparsed("channel", channel.id()));
    }

    void join(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        ChatChannel channel = service.channel(call.arg(0));
        if (channel == null || !service.canUse(player, channel)) {
            throw new CommandFailure("chat.unknown-channel", Placeholder.unparsed("channel", call.arg(0)));
        }
        if (service.hears(player, channel)) {
            throw new CommandFailure("chat.already-member", Placeholder.unparsed("channel", channel.id()));
        }
        if (channel.hasPassword() && !call.has(P + "channel.admin") && !player.getUniqueId().equals(channel.owner())) {
            if (call.size() < 2 || !ChatChannel.hash(channel.key(), call.arg(1)).equals(channel.passwordHash())) {
                throw new CommandFailure("chat.wrong-password", Placeholder.unparsed("channel", channel.id()));
            }
        }
        ChatService.Profile profile = service.profile(player.getUniqueId());
        profile.membership.put(channel.key(), true);
        module.store().setMember(player.getUniqueId(), channel.key(), true);
        core.messages().send(player, "chat.joined", Placeholder.component("channel", name(channel)));
    }

    void leave(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        ChatChannel channel = service.channel(call.arg(0));
        if (channel == null || !service.hears(player, channel)) {
            throw new CommandFailure("chat.not-member", Placeholder.unparsed("channel", call.arg(0)));
        }
        if (!channel.leavable()) {
            throw new CommandFailure("chat.cannot-leave", Placeholder.unparsed("channel", channel.id()));
        }
        ChatService.Profile profile = service.profile(player.getUniqueId());
        profile.membership.put(channel.key(), false);
        module.store().setMember(player.getUniqueId(), channel.key(), false);
        if (channel.key().equals(profile.active)) {
            profile.active = null;
            service.save(profile);
        }
        core.messages().send(player, "chat.left", Placeholder.component("channel", name(channel)));
    }

    void list(CommandCall call) throws CommandFailure {
        Player player = call.player();
        ChatChannel active = service.active(player);
        call.reply("chat.list-header");
        for (ChatChannel channel : service.channels()) {
            if (!service.canUse(player, channel)) {
                continue;
            }
            String state = channel.equals(active) ? "chat.state-focused" : service.hears(player, channel) ? "chat.state-joined" : "chat.state-not-joined";
            call.reply("chat.list-line", Placeholder.component("channel", name(channel)),
                    Placeholder.component("state", core.messages().render(player, state)),
                    Placeholder.unparsed("count", String.valueOf(service.listeners(channel))));
        }
    }

    void info(CommandCall call) throws CommandFailure {
        Player player = call.player();
        ChatChannel channel = call.size() == 0 ? service.active(player) : service.channel(call.arg(0));
        if (channel == null || !service.canUse(player, channel)) {
            throw new CommandFailure("chat.unknown-channel", Placeholder.unparsed("channel", call.argOr(0, "")));
        }
        String owner = channel.owner() == null ? "-" : core.players().byId(channel.owner()).map(KnownPlayer::name).orElse("?");
        core.messages().lines(player, "chat.info",
                Placeholder.component("channel", name(channel)),
                Placeholder.unparsed("owner", owner),
                Placeholder.component("range", channel.range() == 0
                        ? core.messages().render(player, "chat.range-server")
                        : core.messages().render(player, "chat.range-blocks", Placeholder.unparsed("blocks", String.valueOf(channel.range())))),
                Placeholder.unparsed("count", String.valueOf(service.listeners(channel))),
                Placeholder.component("password", core.messages().render(player, channel.hasPassword() ? "chat.yes" : "chat.no")))
                .forEach(player::sendMessage);
    }

    void password(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        ChatChannel channel = owned(call, player, call.arg(0));
        String hash = call.size() >= 2 ? ChatChannel.hash(channel.key(), call.arg(1)) : null;
        service.putCustom(new ChatChannel(channel.id(), channel.letter(), channel.color(), channel.format(), channel.permission(),
                channel.range(), channel.sameWorld(), channel.autoJoin(), channel.leavable(), hash, channel.owner(), true));
        call.reply(hash == null ? "chat.password-removed" : "chat.password-set", Placeholder.unparsed("channel", channel.id()));
    }

    void color(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(2);
        ChatChannel channel = owned(call, player, call.arg(0));
        String color = call.arg(1).toLowerCase(Locale.ROOT);
        if (!ChatSettings.validColor(color)) {
            throw new CommandFailure("chat.invalid-color", Placeholder.unparsed("value", call.arg(1)));
        }
        ChatChannel updated = new ChatChannel(channel.id(), channel.letter(), color, channel.format(), channel.permission(),
                channel.range(), channel.sameWorld(), channel.autoJoin(), channel.leavable(), channel.passwordHash(), channel.owner(), true);
        service.putCustom(updated);
        call.reply("chat.color-set", Placeholder.component("channel", name(updated)));
    }

    private ChatChannel owned(CommandCall call, Player player, String id) throws CommandFailure {
        ChatChannel channel = service.channel(id);
        if (channel == null || !channel.custom()) {
            throw new CommandFailure("chat.not-custom", Placeholder.unparsed("channel", id));
        }
        if (!player.getUniqueId().equals(channel.owner()) && !call.has(P + "channel.admin")) {
            throw new CommandFailure("chat.not-owner", Placeholder.unparsed("channel", channel.id()));
        }
        return channel;
    }

    Component name(ChatChannel channel) {
        TextColor color = TextColor.fromCSSHexString(ChatListener.hex(channel.color()));
        return Component.text("[" + channel.letter() + "] " + channel.id(), color);
    }

    List<String> channelNames(CommandCall call) {
        if (!(call.sender() instanceof Player player)) {
            return List.of();
        }
        return service.channels().stream().filter(c -> service.canUse(player, c)).map(ChatChannel::id).toList();
    }

    void openChannels(Player player, int page) {
        List<ChatChannel> visible = service.channels().stream().filter(c -> service.canUse(player, c)).toList();
        new PagedMenu<>(core.messages(), "chat.menu-title", visible, 4, (viewer, channel) -> {
            ChatChannel active = service.active(viewer);
            boolean member = service.hears(viewer, channel);
            String state = channel.equals(active) ? "chat.state-focused" : member ? "chat.state-joined" : "chat.state-not-joined";
            return new PagedMenu.Entry(Items.icon(wool(channel.color()), name(channel),
                    core.messages().lines(viewer, "chat.menu-lore",
                            Placeholder.component("state", core.messages().render(viewer, state)),
                            Placeholder.unparsed("count", String.valueOf(service.listeners(channel))))),
                    (clicker, click) -> {
                        clicker.closeInventory();
                        if (click.isRightClick() && member && channel.leavable()) {
                            core.commands().execute(core.commands().spec("channel"), clicker, core.commands().settings("channel").name(),
                                    new String[]{"leave", channel.id()});
                        } else if (!member && channel.hasPassword()) {
                            core.dialogs().textInput(clicker, name(channel), core.messages().render(clicker, "chat.password-label"), "", 64,
                                    value -> core.commands().execute(core.commands().spec("channel"), clicker,
                                            core.commands().settings("channel").name(), new String[]{"join", channel.id(), value}));
                        } else {
                            focus(clicker, channel);
                        }
                    });
        }).open(player, page);
    }

    private static Material wool(String color) {
        return switch (color) {
            case "black" -> Material.BLACK_WOOL;
            case "dark_blue", "blue" -> Material.BLUE_WOOL;
            case "dark_green" -> Material.GREEN_WOOL;
            case "green" -> Material.LIME_WOOL;
            case "dark_aqua" -> Material.CYAN_WOOL;
            case "aqua" -> Material.LIGHT_BLUE_WOOL;
            case "dark_red", "red" -> Material.RED_WOOL;
            case "dark_purple" -> Material.PURPLE_WOOL;
            case "light_purple" -> Material.MAGENTA_WOOL;
            case "gold" -> Material.ORANGE_WOOL;
            case "yellow" -> Material.YELLOW_WOOL;
            case "gray" -> Material.LIGHT_GRAY_WOOL;
            case "dark_gray" -> Material.GRAY_WOOL;
            default -> Material.WHITE_WOOL;
        };
    }

    // private messages

    void message(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(2);
        Player target = call.online(0);
        send(call, player, target, call.joinFrom(1));
    }

    void reply(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        UUID last = service.profile(player.getUniqueId()).replyTo;
        Player target = last == null ? null : Bukkit.getPlayer(last);
        if (target == null) {
            throw new CommandFailure("chat.no-reply");
        }
        send(call, player, target, call.joinFrom(0));
    }

    private void send(CommandCall call, Player player, Player target, String text) throws CommandFailure {
        ChatSettings settings = module.settings();
        if (!settings.privateMessages()) {
            throw new CommandFailure("chat.pm-disabled-server");
        }
        if (target.equals(player)) {
            throw new CommandFailure("player.self");
        }
        if (!settings.mutedPrivateMessages() && service.mute(player.getUniqueId()).isPresent()) {
            throw new CommandFailure("chat.muted");
        }
        ChatService.Profile targetProfile = service.profile(target.getUniqueId());
        boolean bypass = call.has(P + "privatemessages.bypass");
        if (!bypass && !targetProfile.privateMessages) {
            throw new CommandFailure("chat.pm-off", Placeholder.unparsed("player", target.getName()));
        }
        if (!call.has(P + "ignore.exempt") && targetProfile.ignored.contains(player.getUniqueId())) {
            throw new CommandFailure("chat.pm-blocked", Placeholder.unparsed("player", target.getName()));
        }
        if (text.length() > settings.maxLength()) {
            text = text.substring(0, settings.maxLength());
        }
        if (settings.filterEnabled() && !call.has(P + "bypass.filter")) {
            text = module.filter().censor(text);
        }
        Component message = call.has(P + "format") ? ChatListener.PLAYER_FORMAT.deserialize(text) : Component.text(text);
        core.messages().send(player, "chat.pm-to", Placeholder.unparsed("player", target.getName()), Placeholder.component("message", message));
        core.messages().send(target, "chat.pm-from", Placeholder.unparsed("player", player.getName()), Placeholder.component("message", message));
        service.profile(player.getUniqueId()).replyTo = target.getUniqueId();
        targetProfile.replyTo = player.getUniqueId();
        for (Player spy : Bukkit.getOnlinePlayers()) {
            if (spy.equals(player) || spy.equals(target)) {
                continue;
            }
            if (service.profile(spy.getUniqueId()).spy && core.permissions().has(spy, P + "socialspy")) {
                core.messages().send(spy, "chat.spy", Placeholder.unparsed("from", player.getName()),
                        Placeholder.unparsed("to", target.getName()), Placeholder.component("message", message));
            }
        }
    }

    void togglePrivateMessages(CommandCall call) throws CommandFailure {
        ChatService.Profile profile = service.profile(call.player().getUniqueId());
        profile.privateMessages = !profile.privateMessages;
        service.save(profile);
        call.reply(profile.privateMessages ? "chat.pm-enabled" : "chat.pm-disabled");
    }

    void toggleMentions(CommandCall call) throws CommandFailure {
        ChatService.Profile profile = service.profile(call.player().getUniqueId());
        profile.mentions = !profile.mentions;
        service.save(profile);
        call.reply(profile.mentions ? "chat.mentions-enabled" : "chat.mentions-disabled");
    }

    void spy(CommandCall call) throws CommandFailure {
        ChatService.Profile profile = service.profile(call.player().getUniqueId());
        profile.spy = !profile.spy;
        service.save(profile);
        call.reply(profile.spy ? "chat.spy-enabled" : "chat.spy-disabled");
    }

    // ignore

    void ignore(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer other = call.known(0);
        if (other.uuid().equals(player.getUniqueId())) {
            throw new CommandFailure("player.self");
        }
        ChatService.Profile profile = service.profile(player.getUniqueId());
        boolean ignored = !profile.ignored.contains(other.uuid());
        if (ignored) {
            profile.ignored.add(other.uuid());
        } else {
            profile.ignored.remove(other.uuid());
        }
        module.store().setIgnored(player.getUniqueId(), other.uuid(), ignored);
        call.reply(ignored ? "chat.ignored" : "chat.unignored", Placeholder.unparsed("player", other.name()));
    }

    void ignoreList(CommandCall call) throws CommandFailure {
        Player player = call.player();
        List<String> names = new ArrayList<>();
        for (UUID uuid : service.profile(player.getUniqueId()).ignored) {
            names.add(core.players().byId(uuid).map(KnownPlayer::name).orElse(uuid.toString()));
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        if (names.isEmpty()) {
            call.reply("chat.ignore-list-empty");
            return;
        }
        call.reply("chat.ignore-list-header", Placeholder.unparsed("count", String.valueOf(names.size())));
        for (String name : names) {
            // Ignore toggles, so the button only acts while the player is still ignored.
            UUID ignored = core.players().byName(name).map(KnownPlayer::uuid).orElse(null);
            core.interactions().sendLine(player, ChatModule.ID,
                    core.messages().render(player, "chat.list-entry", Placeholder.unparsed("player", name)),
                    Button.run(ButtonRole.POSITIVE, "interactive.button.unignore", "ignore", name)
                            .hover("chat.hover-unignore", Placeholder.unparsed("player", name))
                            .guard(p -> ignored != null && service.profile(p.getUniqueId()).ignored.contains(ignored)).once());
        }
    }

    // moderation

    void mute(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        KnownPlayer target = call.known(0);
        Duration duration = call.size() >= 2 ? Durations.parse(call.arg(1)) : null;
        String reason = call.size() > (duration == null ? 1 : 2) ? call.joinFrom(duration == null ? 1 : 2) : null;
        long until = duration == null ? 0 : System.currentTimeMillis() + duration.toMillis();
        service.mute(new ChatStore.Mute(target.uuid(), until, reason, call.sender().getName()));
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(),
                "chat mute" + (duration == null ? "" : " " + Durations.format(duration)) + (reason == null ? "" : " (" + reason + ")"),
                target.name());
        call.reply(duration == null ? "chat.mute-set" : "chat.mute-set-for", Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("time", duration == null ? "" : Durations.format(duration)));
        Player online = Bukkit.getPlayer(target.uuid());
        if (online != null) {
            core.messages().send(online, duration == null ? "chat.muted" : "chat.muted-for",
                    Placeholder.unparsed("time", duration == null ? "" : Durations.format(duration)),
                    Placeholder.unparsed("reason", reason == null ? "-" : reason));
        }
    }

    void unmute(CommandCall call) throws CommandFailure {
        KnownPlayer target = call.known(0);
        if (!service.unmute(target.uuid())) {
            throw new CommandFailure("chat.not-muted", Placeholder.unparsed("player", target.name()));
        }
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), "chat unmute", target.name());
        call.reply("chat.unmuted", Placeholder.unparsed("player", target.name()));
        Player online = Bukkit.getPlayer(target.uuid());
        if (online != null) {
            core.messages().send(online, "chat.you-unmuted");
        }
    }

    void mutes(CommandCall call) {
        var list = service.mutes();
        if (list.isEmpty()) {
            call.reply("chat.mutes-empty");
            return;
        }
        call.reply("chat.mutes-header", Placeholder.unparsed("count", String.valueOf(list.size())));
        for (ChatStore.Mute mute : list) {
            String name = core.players().byId(mute.uuid()).map(KnownPlayer::name).orElse(mute.uuid().toString());
            core.interactions().sendLine(call.sender(), ChatModule.ID, core.messages().render(call.sender(),
                            mute.until() == 0 ? "chat.mutes-line" : "chat.mutes-line-timed", Placeholder.unparsed("player", name),
                            Placeholder.unparsed("time", Durations.format(Duration.ofMillis(Math.max(0, mute.until() - System.currentTimeMillis())))),
                            Placeholder.unparsed("reason", mute.reason() == null ? "-" : mute.reason()),
                            Placeholder.unparsed("actor", mute.actor() == null ? "-" : mute.actor())),
                    Button.run(ButtonRole.POSITIVE, "interactive.button.unmute", "chatunmute", name)
                            .hover("chat.hover-unmute", Placeholder.unparsed("player", name)).once());
        }
    }

    void clear(CommandCall call) {
        Component blank = Component.text(" ");
        int lines = module.settings().clearLines();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!core.permissions().has(player, P + "clear.bypass")) {
                for (int i = 0; i < lines; i++) {
                    player.sendMessage(blank);
                }
            }
            core.messages().send(player, "chat.cleared", Placeholder.unparsed("player", call.sender().getName()));
        }
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), "clear chat", "");
    }

    void lock(CommandCall call) {
        boolean locked = !service.locked();
        service.locked(locked);
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), locked ? "lock chat" : "unlock chat", "");
        for (Player player : Bukkit.getOnlinePlayers()) {
            core.messages().send(player, locked ? "chat.lock-on" : "chat.lock-off", Placeholder.unparsed("player", call.sender().getName()));
        }
        if (!(call.sender() instanceof Player)) {
            call.reply(locked ? "chat.lock-on" : "chat.lock-off", Placeholder.unparsed("player", call.sender().getName()));
        }
    }

    void broadcast(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        Component message = ChatListener.PLAYER_FORMAT.deserialize(call.joinFrom(0));
        for (Player player : Bukkit.getOnlinePlayers()) {
            core.messages().send(player, "chat.broadcast", Placeholder.component("message", message));
        }
        CommandSender console = Bukkit.getConsoleSender();
        core.messages().send(console, "chat.broadcast", Placeholder.component("message", message));
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), "broadcast", call.joinFrom(0));
    }

    /** Shows a player's prefix, suffix and group as chat lines show them, and where they came from. */
    void prefixInfo(CommandCall call) throws CommandFailure {
        Player target;
        if (call.size() >= 1) {
            call.require(ChatService.P + "prefix.info.others");
            target = call.online(0);
        } else {
            target = call.player();
        }
        ChatPrefixes prefixes = module.prefixes();
        ChatPrefixes.Resolved resolved = prefixes.of(target);
        ChatPrefixes.Meta meta = resolved.meta();
        Component none = core.messages().render(call.sender(), "chat.prefix.none");
        call.reply("chat.prefix.info", Placeholder.unparsed("player", target.getName()),
                Placeholder.component("prefix", meta.prefix().isEmpty() ? none : prefixes.component(meta.prefix())),
                Placeholder.component("suffix", meta.suffix().isEmpty() ? none : prefixes.component(meta.suffix())),
                Placeholder.component("group", meta.group().isEmpty() ? none : Component.text(meta.group())));
        call.reply("chat.prefix.source", Placeholder.unparsed("policy", prefixes.settings().policy().name()),
                Placeholder.component("source", core.messages().render(call.sender(), switch (resolved.source()) {
                    case NONE -> "chat.prefix.source-none";
                    case OWN -> "chat.prefix.source-own";
                    case LUCKPERMS -> "chat.prefix.source-luckperms";
                    case VAULT -> "chat.prefix.source-vault";
                    case MIXED -> "chat.prefix.source-mixed";
                })));
    }
}
