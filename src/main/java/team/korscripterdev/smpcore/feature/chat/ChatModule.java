package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.chat.PlayerMeta;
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

/**
 * Chat channels with player heads, local range chat, private messages, mentions, sharing, filters and moderation.
 */
public final class ChatModule implements SmpModule {

    public static final String ID = "chat";
    private static final String P = ChatService.P;

    private final SMPCore core;
    private final ChatService service;
    private final ChatCommands commands;
    private volatile ChatStore store;
    private volatile ChatSettings settings;
    private volatile ChatFilter filter = new ChatFilter(List.of());
    private volatile ChatPrefixes prefixes;

    public ChatModule(SMPCore core) {
        this.core = core;
        this.service = new ChatService(core, this);
        this.commands = new ChatCommands(core, this, service);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return ChatStore.MIGRATIONS;
    }

    ChatStore store() {
        return store;
    }

    ChatSettings settings() {
        return settings;
    }

    ChatFilter filter() {
        return filter;
    }

    ChatPrefixes prefixes() {
        return prefixes;
    }

    private Suggester online() {
        return call -> call.size() <= 1 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
    }

    private Suggester known() {
        return call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of();
    }

    private Suggester channelArg() {
        return call -> call.size() <= 1 ? commands.channelNames(call) : List.of();
    }

    @Override
    public void declare(Declarations d) {
        ChatCommands c = commands;
        SubcommandRouter channel = new SubcommandRouter()
                .route("create", List.of("c"), P + "channel.create", "{name} [{password}]", c::create)
                .route("delete", List.of("del"), P + "channel.create", "{channel}", c::delete, channelArg())
                .route("join", List.of("j"), P + "use", "{channel} [{password}]", c::join, channelArg())
                .route("leave", List.of("lv"), P + "use", "{channel}", c::leave, channelArg())
                .route("list", List.of("ls"), P + "use", "", c::list)
                .route("info", List.of("i"), P + "use", "[{channel}]", c::info, channelArg())
                .route("password", List.of("pw"), P + "channel.create", "{channel} [{password}]", c::password, channelArg())
                .route("color", List.of("col"), P + "channel.create", "{channel} {color}", c::color, channelArg())
                .fallback(c::focusOrSay);
        d.command("channel", "ch").feature("channel-focus").permission(P + "use").playerOnly().usage("[{channel}] [{message}]")
                .router(channel).suggest(call -> {
                    List<String> subs = channel.suggest(call);
                    if (call.size() <= 1) {
                        List<String> all = new java.util.ArrayList<>(subs);
                        all.addAll(commands.channelNames(call));
                        return all;
                    }
                    return subs;
                });
        d.command("channels", "chs").feature("channel-menu").permission(P + "use").playerOnly().handler(call -> c.openChannels(call.player(), 0));
        d.command("message", "msg").alias("tell", "w", "whisper").feature("private-message").permission(P + "message").playerOnly()
                .usage("{player} {message}").handler(c::message).suggest(online());
        d.command("reply", "r").feature("reply").permission(P + "message").playerOnly().usage("{message}").handler(c::reply);
        d.command("messagetoggle", "msgtoggle").feature("private-message-toggle").permission(P + "message").playerOnly()
                .handler(c::togglePrivateMessages);
        d.command("ignore", "ig").feature("ignore").permission(P + "ignore").playerOnly().usage("{player}").handler(c::ignore).suggest(known());
        d.command("ignorelist", "igl").feature("ignore-list").permission(P + "ignore").playerOnly().handler(c::ignoreList);
        d.command("chatmentions", "cmentions").feature("mention-toggle").permission(P + "use").playerOnly().handler(c::toggleMentions);
        d.command("socialspy", "spy").feature("social-spy").permission(P + "socialspy").playerOnly().handler(c::spy);
        d.command("chatmute", "cmute").feature("mute").permission(P + "mute").usage("{player} [{duration}] [{reason}]").handler(c::mute)
                .suggest(known());
        d.command("chatunmute", "cunmute").feature("unmute").permission(P + "mute").usage("{player}").handler(c::unmute).suggest(known());
        d.command("chatmutes", "cmutes").feature("mute-list").permission(P + "mute").handler(c::mutes);
        d.command("clearchat", "cc").feature("clear").permission(P + "clear").handler(c::clear);
        d.command("chatlock", "clk").feature("lock").permission(P + "lock").handler(c::lock);
        d.command("chatprefix", "cpx").feature("prefix-info").permission(P + "prefix.info").usage("[{player}]")
                .handler(c::prefixInfo).suggest(online());
        d.command("broadcast", "bc").feature("broadcast").permission(P + "broadcast").usage("{message}").handler(c::broadcast);

        d.feature("channels").setting("channels").unitTested();
        d.feature("player-heads").setting("show-heads");
        d.feature("format").setting("format");
        d.feature("global-channel").setting("channels.global");
        d.feature("local-channel").setting("channels.local");
        d.feature("range").setting("channels");
        d.feature("same-world").setting("channels");
        d.feature("channel-permissions").setting("channels");
        d.feature("channel-focus").permission(P + "use").command("channel");
        d.feature("channel-say").permission(P + "use").command("channel");
        d.feature("channel-join").permission(P + "use").command("channel");
        d.feature("channel-leave").permission(P + "use").command("channel");
        d.feature("channel-list").permission(P + "use").command("channel");
        d.feature("channel-info").permission(P + "use").command("channel");
        d.feature("channel-menu").permission(P + "use").command("channels").gui("chest:channels");
        d.feature("channel-create").permission(P + "channel.create").command("channel").setting("custom-channels");
        d.feature("channel-delete").permission(P + "channel.create").command("channel");
        d.feature("channel-password").permission(P + "channel.create").command("channel").gui("dialog:channel-password");
        d.feature("channel-color").permission(P + "channel.create").command("channel");
        d.feature("channel-limit").permission(P + "channel.limit.<n>").setting("custom-channels.limit");
        d.feature("channel-admin").permission(P + "channel.admin").command("channel");
        d.feature("nobody-heard").setting("nobody-heard-notice");
        d.feature("private-message").permission(P + "message").command("message");
        d.feature("reply").permission(P + "message").command("reply");
        d.feature("private-message-toggle").permission(P + "message").command("messagetoggle");
        d.feature("private-message-bypass").permission(P + "privatemessages.bypass");
        d.feature("social-spy").permission(P + "socialspy").command("socialspy");
        d.feature("ignore").permission(P + "ignore").command("ignore");
        d.feature("ignore-list").permission(P + "ignore").command("ignorelist");
        d.feature("ignore-exempt").permission(P + "ignore.exempt");
        d.feature("mentions").setting("mentions").unitTested();
        d.feature("mention-highlight").setting("mentions.color");
        d.feature("mention-sound").setting("mentions.sound");
        d.feature("mention-toggle").permission(P + "use").command("chatmentions");
        d.feature("item-sharing").permission(P + "share.item").setting("sharing.item");
        d.feature("position-sharing").permission(P + "share.position").setting("sharing.position");
        d.feature("player-formatting").permission(P + "format");
        d.feature("word-filter").setting("filter").unitTested();
        d.feature("anti-spam-interval").setting("spam.min-interval");
        d.feature("anti-spam-duplicate").setting("spam.duplicate-window").unitTested();
        d.feature("anti-caps").setting("spam.caps-percent").unitTested();
        d.feature("length-limit").setting("max-length");
        d.feature("spam-bypass").permission(P + "bypass.spam");
        d.feature("filter-bypass").permission(P + "bypass.filter");
        d.feature("mute").permission(P + "mute").command("chatmute");
        d.feature("timed-mute").permission(P + "mute").command("chatmute");
        d.feature("unmute").permission(P + "mute").command("chatunmute");
        d.feature("mute-list").permission(P + "mute").command("chatmutes");
        d.feature("clear").permission(P + "clear").command("clearchat").setting("clear-chat.lines");
        d.feature("clear-bypass").permission(P + "clear.bypass");
        d.feature("lock").permission(P + "lock").command("chatlock");
        d.feature("lock-bypass").permission(P + "lock.bypass");
        d.feature("broadcast").permission(P + "broadcast").command("broadcast");
        d.feature("menu-entry").gui("dialog:menu");

        d.permission(P + "use", PermissionDefault.TRUE, "channel-focus");
        d.permission(P + "channel.create", PermissionDefault.TRUE, "channel-create");
        d.permission(P + "channel.admin", PermissionDefault.OP, "channel-admin");
        d.permission(P + "channel.limit.unlimited", PermissionDefault.OP, "channel-limit");
        d.permission(P + "channel.staff", PermissionDefault.OP, "channel-permissions");
        d.permission(P + "message", PermissionDefault.TRUE, "private-message");
        d.permission(P + "privatemessages.bypass", PermissionDefault.OP, "private-message-bypass");
        d.permission(P + "socialspy", PermissionDefault.OP, "social-spy");
        d.permission(P + "ignore", PermissionDefault.TRUE, "ignore");
        d.permission(P + "ignore.exempt", PermissionDefault.OP, "ignore-exempt");
        d.permission(P + "share.item", PermissionDefault.TRUE, "item-sharing");
        d.permission(P + "share.position", PermissionDefault.TRUE, "position-sharing");
        d.permission(P + "format", PermissionDefault.OP, "player-formatting");
        d.permission(P + "bypass.spam", PermissionDefault.OP, "spam-bypass");
        d.permission(P + "bypass.filter", PermissionDefault.OP, "filter-bypass");
        d.permission(P + "mute", PermissionDefault.OP, "mute");
        d.permission(P + "clear", PermissionDefault.OP, "clear");
        d.permission(P + "clear.bypass", PermissionDefault.OP, "clear-bypass");
        d.permission(P + "lock", PermissionDefault.OP, "lock");
        d.permission(P + "lock.bypass", PermissionDefault.OP, "lock-bypass");
        d.permission(P + "broadcast", PermissionDefault.OP, "broadcast");
        d.feature("prefixes").setting("prefixes.policy").setting("format");
        d.feature("prefixes-own").setting("prefixes.own");
        d.feature("prefixes-luckperms").integration("LuckPerms").setting("prefixes.external");
        d.feature("prefixes-vault").integration("Vault").setting("prefixes.external");
        d.feature("prefixes-policy").setting("prefixes.policy").unitTested();
        d.feature("prefixes-legacy-colors").unitTested();
        d.feature("prefix-info").permission(P + "prefix.info").command("chatprefix");
        d.feature("prefix-info-others").permission(P + "prefix.info.others").command("chatprefix");
        d.permission(P + "prefix.info", PermissionDefault.OP, "prefix-info");
        d.permission(P + "prefix.info.others", PermissionDefault.OP, "prefix-info-others");
        d.feature("placeholder-prefix").integration("PlaceholderAPI");
        d.feature("placeholder-suffix").integration("PlaceholderAPI");
        d.feature("placeholder-group").integration("PlaceholderAPI");
        d.feature("placeholder-channel").integration("PlaceholderAPI");
        d.feature("placeholder-channel-letter").integration("PlaceholderAPI");
        d.feature("placeholder-muted").integration("PlaceholderAPI");
        d.feature("placeholder-locked").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        apply(context);
        context.provide(PlayerMeta.class, new PlayerMeta() {
            @Override
            public Component prefix(Player player) {
                return prefixes.component(prefixes.of(player).meta().prefix());
            }

            @Override
            public Component suffix(Player player) {
                return prefixes.component(prefixes.of(player).meta().suffix());
            }

            @Override
            public String group(Player player) {
                return prefixes.of(player).meta().group();
            }
        });
        store = new ChatStore(core.database());
        service.loadCustom();
        service.loadMutes();
        context.listen(new ChatListener(core, this, service));
        for (Player player : Bukkit.getOnlinePlayers()) {
            service.load(player);
        }
        context.timer(service::snapshotPositions, 10L, 10L);
        context.timer(() -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                service.refresh(player, service.profile(player.getUniqueId()));
            }
        }, 1200L, 1200L);
        core.mainMenu().add(new MainMenu.Entry("chat", MainMenu.Section.PLAYER, 60, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "chat.menu"), p -> Component.empty(), p -> commands.openChannels(p, 0)));
        context.onClose(() -> core.mainMenu().remove("chat"));
    }

    @Override
    public void reload(ModuleContext context) {
        apply(context);
        service.loadCustom();
    }

    private void apply(ModuleContext context) {
        settings = ChatSettings.read(context.settings());
        filter = new ChatFilter(settings.filterWords());
        ChatPrefixes.Settings prefixSettings = ChatPrefixes.Settings.read(context.settings());
        if (prefixes == null) {
            prefixes = new ChatPrefixes(core.logger(), text -> core.messages().deserialize(text), prefixSettings);
        } else {
            prefixes.settings(prefixSettings);
        }
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        // the focused channel depends on the player's permissions, so it is only known while they are online
        context.onClose(r.register(ID, "chat_channel", "placeholder-channel",
                (p, a) -> p instanceof org.bukkit.entity.Player online ? service.active(online).id() : ""));
        context.onClose(r.register(ID, "chat_channel_letter", "placeholder-channel-letter",
                (p, a) -> p instanceof org.bukkit.entity.Player online ? service.active(online).letter() : ""));
        context.onClose(r.register(ID, "chat_muted", "placeholder-muted", (p, a) -> r.yesNo(p, service.mute(p.getUniqueId()).isPresent())));
        context.onClose(r.register(new PlaceholderRegistry.Entry("chat_locked", ID, ID + ".placeholder-locked", "", false,
                (p, a) -> r.yesNo(p, service.locked()))));
        // prefixes may depend on the player's permissions and world, so they are only known while they are online
        context.onClose(r.register(ID, "chat_prefix", "placeholder-prefix", (p, a) -> p instanceof org.bukkit.entity.Player online
                ? prefixes.legacy(prefixes.of(online).meta().prefix()) : ""));
        context.onClose(r.register(ID, "chat_suffix", "placeholder-suffix", (p, a) -> p instanceof org.bukkit.entity.Player online
                ? prefixes.legacy(prefixes.of(online).meta().suffix()) : ""));
        context.onClose(r.register(ID, "chat_group", "placeholder-group", (p, a) -> p instanceof org.bukkit.entity.Player online
                ? prefixes.of(online).meta().group() : ""));
    }
}
