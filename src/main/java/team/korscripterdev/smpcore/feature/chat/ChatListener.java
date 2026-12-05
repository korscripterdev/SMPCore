package team.korscripterdev.smpcore.feature.chat;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.core.SMPCore;

import java.time.Duration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

final class ChatListener implements Listener {

    /** Formatting players with smpcore.chat.format may use: colours and decorations only, no clicks or hovers. */
    static final MiniMessage PLAYER_FORMAT = MiniMessage.builder()
            .tags(TagResolver.resolver(StandardTags.color(), StandardTags.decorations(), StandardTags.gradient(),
                    StandardTags.rainbow(), StandardTags.reset()))
            .build();

    private static final Pattern ITEM = Pattern.compile("\\[(item|i)]", Pattern.CASE_INSENSITIVE);
    private static final Pattern POSITION = Pattern.compile("\\[(pos|position|loc)]", Pattern.CASE_INSENSITIVE);

    private final SMPCore core;
    private final ChatModule module;
    private final ChatService service;

    ChatListener(SMPCore core, ChatModule module, ChatService service) {
        this.core = core;
        this.module = module;
        this.service = service;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.load(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        for (ChatService.Profile profile : service.profiles()) {
            if (uuid.equals(profile.replyTo)) {
                profile.replyTo = null;
            }
        }
        service.unload(uuid);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        ChatSettings settings = module.settings();
        ChatService.Profile profile = service.profile(player.getUniqueId());
        ChatChannel channel = service.forMessage(player);

        if (service.locked() && !core.permissions().has(player, ChatService.P + "lock.bypass")) {
            cancel(event, player, "chat.locked");
            return;
        }
        var mute = service.mute(player.getUniqueId());
        if (mute.isPresent()) {
            cancel(event, player, mute.get().until() == 0 ? "chat.muted" : "chat.muted-for",
                    Placeholder.unparsed("time", Durations.format(Duration.ofMillis(Math.max(0, mute.get().until() - System.currentTimeMillis())))),
                    Placeholder.unparsed("reason", mute.get().reason() == null ? "-" : mute.get().reason()));
            return;
        }

        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (text.length() > settings.maxLength()) {
            text = text.substring(0, settings.maxLength());
        }
        long now = System.currentTimeMillis();
        if (!core.permissions().has(player, ChatService.P + "bypass.spam")) {
            if (now - profile.lastMessageAt < settings.minInterval().toMillis()) {
                cancel(event, player, "chat.too-fast");
                return;
            }
            String normalised = ChatFilter.normalise(text);
            if (!normalised.isEmpty() && normalised.equals(profile.lastMessage)
                    && now - profile.lastMessageAt < settings.duplicateWindow().toMillis()) {
                cancel(event, player, "chat.duplicate");
                return;
            }
            if (ChatFilter.tooManyCaps(text, settings.capsPercent(), settings.capsMinLength())) {
                text = text.toLowerCase(java.util.Locale.ROOT);
            }
        }
        profile.lastMessageAt = now;
        profile.lastMessage = ChatFilter.normalise(text);

        if (settings.filterEnabled() && !core.permissions().has(player, ChatService.P + "bypass.filter")) {
            text = module.filter().censor(text);
        }

        Component message = core.permissions().has(player, ChatService.P + "format")
                ? PLAYER_FORMAT.deserialize(text) : Component.text(text);
        message = share(player, message, settings);

        if (!service.hears(player, channel)) {
            profile.membership.put(channel.key(), true);
            module.store().setMember(player.getUniqueId(), channel.key(), true);
        }

        boolean exempt = core.permissions().has(player, ChatService.P + "ignore.exempt");
        ChatService.Position origin = profile.position;
        Set<UUID> mentioned = new HashSet<>();
        int heardBy = 0;
        Iterator<Audience> viewers = event.viewers().iterator();
        while (viewers.hasNext()) {
            if (!(viewers.next() instanceof Player viewer)) {
                continue;
            }
            if (viewer.equals(player)) {
                continue;
            }
            ChatService.Profile other = service.profile(viewer.getUniqueId());
            boolean inRange = channel.range() == 0 && !channel.sameWorld()
                    || origin != null && other.position != null && origin.within(other.position, channel.range(), channel.sameWorld());
            if (!service.hears(viewer, channel) || !inRange || (!exempt && other.ignored.contains(player.getUniqueId()))) {
                viewers.remove();
                continue;
            }
            heardBy++;
            if (settings.mentions() && other.mentions && ChatFilter.mentions(text, viewer.getName())) {
                mentioned.add(viewer.getUniqueId());
            }
        }

        Component head = profile.head;
        ChatPrefixes.Meta meta = module.prefixes().of(player).meta();
        Component prefix = module.prefixes().component(meta.prefix());
        Component suffix = module.prefixes().component(meta.suffix());
        String group = meta.group();
        Component letter = Component.text(channel.letter(), TextColor.fromCSSHexString(hex(channel.color())));
        Component finalMessage = message;
        Component[] plain = new Component[1];
        event.message(finalMessage);
        event.renderer((source, displayName, msg, viewer) -> {
            boolean highlight = viewer instanceof Player p && mentioned.contains(p.getUniqueId());
            if (!highlight && plain[0] != null) {
                return plain[0];
            }
            Component body = highlight ? highlight(msg, ((Player) viewer).getName(), settings.mentionColor()) : msg;
            Component line = core.messages().deserialize(channel.format(),
                    Placeholder.component("player_head", head),
                    Placeholder.component("channel", letter),
                    Placeholder.component("prefix", prefix),
                    Placeholder.component("suffix", suffix),
                    Placeholder.unparsed("group", group),
                    Placeholder.component("name", displayName),
                    Placeholder.component("message", body));
            if (!highlight) {
                plain[0] = line;
            }
            return line;
        });

        if (!mentioned.isEmpty()) {
            core.sync(() -> {
                for (UUID uuid : mentioned) {
                    Player target = org.bukkit.Bukkit.getPlayer(uuid);
                    if (target != null) {
                        if (settings.mentionSound()) {
                            target.playSound(Sound.sound(org.bukkit.Sound.ENTITY_EXPERIENCE_ORB_PICKUP, Sound.Source.PLAYER, 0.7f, 1.2f));
                        }
                        core.messages().actionBar(target, "chat.mentioned", Placeholder.unparsed("player", player.getName()));
                    }
                }
            });
        }
        if (heardBy == 0 && channel.range() > 0 && settings.nobodyHeardNotice()) {
            core.messages().send(player, "chat.nobody-heard");
        }
    }

    private void cancel(AsyncChatEvent event, Player player, String key, TagResolver... resolvers) {
        event.setCancelled(true);
        core.messages().send(player, key, resolvers);
    }

    private Component share(Player player, Component message, ChatSettings settings) {
        if (settings.itemSharing() && core.permissions().has(player, ChatService.P + "share.item")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!held.getType().isAir()) {
                Component item = held.clone().displayName();
                message = message.replaceText(TextReplacementConfig.builder().match(ITEM).times(1).replacement(item).build());
            }
        }
        if (settings.positionSharing() && core.permissions().has(player, ChatService.P + "share.position")) {
            Location location = player.getLocation();
            Component position = core.messages().render(player, "chat.position",
                    Placeholder.unparsed("world", location.getWorld().getName()),
                    Placeholder.unparsed("x", String.valueOf(location.getBlockX())),
                    Placeholder.unparsed("y", String.valueOf(location.getBlockY())),
                    Placeholder.unparsed("z", String.valueOf(location.getBlockZ())));
            message = message.replaceText(TextReplacementConfig.builder().match(POSITION).times(1).replacement(position).build());
        }
        return message;
    }

    static Component highlight(Component message, String name, String color) {
        TextColor textColor = TextColor.fromCSSHexString(hex(color));
        return message.replaceText(TextReplacementConfig.builder().match(ChatFilter.mentionPattern(name))
                .replacement((match, builder) -> builder.color(textColor)).build());
    }

    /** Colour names and #rrggbb values from the config as a hex string. */
    static String hex(String color) {
        if (color.startsWith("#")) {
            return color;
        }
        var named = net.kyori.adventure.text.format.NamedTextColor.NAMES.value(color);
        return named == null ? "#ffffff" : named.asHexString();
    }
}
