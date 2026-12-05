package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

record ChatSettings(
        String format,
        boolean showHeads,
        String defaultChannel,
        Map<String, ChatChannel> channels,
        boolean customChannels,
        int customChannelLimit,
        String customColor,
        int customRange,
        Duration minInterval,
        Duration duplicateWindow,
        int capsPercent,
        int capsMinLength,
        boolean filterEnabled,
        List<String> filterWords,
        boolean mentions,
        String mentionColor,
        boolean mentionSound,
        boolean itemSharing,
        boolean positionSharing,
        boolean privateMessages,
        boolean mutedPrivateMessages,
        boolean nobodyHeardNotice,
        int clearLines,
        int maxLength) {

    static final Pattern CHANNEL_ID = Pattern.compile("[a-z0-9_]{2,16}");

    static final String DEFAULT_FORMAT =
            "<player_head> <channel> <white>|</white> <prefix><gray><name></gray><suffix> <white>></white> <white><message></white>";

    static ChatSettings read(SettingsReader r) {
        String format = r.string("format", DEFAULT_FORMAT);
        Map<String, ChatChannel> channels = new LinkedHashMap<>();
        ConfigurationSection section = r.section() == null ? null : r.section().getConfigurationSection("channels");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                String key = id.toLowerCase(Locale.ROOT);
                if (!CHANNEL_ID.matcher(key).matches()) {
                    r.problems().add("channels." + id + ": channel ids use 2 to 16 lowercase letters, digits or _");
                    continue;
                }
                SettingsReader c = r.child("channels." + id);
                channels.put(key, new ChatChannel(key,
                        letter(c.string("letter", key.substring(0, 1))),
                        color(r, "channels." + id + ".color", c.string("color", "white")),
                        c.string("format", format),
                        c.string("permission", ""),
                        c.integer("range", 0, 0, 100_000),
                        c.bool("same-world", false),
                        c.bool("auto-join", true),
                        c.bool("leavable", true),
                        null, null, false));
            }
        }
        if (channels.isEmpty()) {
            r.problems().add("channels: no valid channel, using a global channel");
            channels.put("global", new ChatChannel("global", "G", "blue", format, "", 0, false, true, false, null, null, false));
        }
        String defaultChannel = r.string("default-channel", "global").toLowerCase(Locale.ROOT);
        if (!channels.containsKey(defaultChannel)) {
            r.problems().add("default-channel: '" + defaultChannel + "' is not a configured channel");
            defaultChannel = channels.keySet().iterator().next();
        }
        return new ChatSettings(
                format,
                r.bool("show-heads", true),
                defaultChannel,
                Map.copyOf(channels),
                r.bool("custom-channels.enabled", true),
                r.integer("custom-channels.limit", 1, 0, 100),
                color(r, "custom-channels.color", r.string("custom-channels.color", "light_purple")),
                r.integer("custom-channels.range", 0, 0, 100_000),
                r.duration("spam.min-interval", Duration.ofMillis(750), Duration.ZERO, Duration.ofMinutes(5)),
                r.duration("spam.duplicate-window", Duration.ofSeconds(20), Duration.ZERO, Duration.ofHours(1)),
                r.integer("spam.caps-percent", 70, 0, 100),
                r.integer("spam.caps-min-length", 8, 1, 256),
                r.bool("filter.enabled", true),
                List.copyOf(r.strings("filter.words", List.of())),
                r.bool("mentions.enabled", true),
                color(r, "mentions.color", r.string("mentions.color", "yellow")),
                r.bool("mentions.sound", true),
                r.bool("sharing.item", true),
                r.bool("sharing.position", true),
                r.bool("private-messages.enabled", true),
                r.bool("private-messages.allowed-while-muted", false),
                r.bool("nobody-heard-notice", true),
                r.integer("clear-chat.lines", 100, 1, 500),
                r.integer("max-length", 256, 16, 256));
    }

    private static String letter(String value) {
        return value.isEmpty() ? "?" : value.substring(0, Math.min(2, value.length()));
    }

    private static String color(SettingsReader r, String path, String value) {
        String name = value.toLowerCase(Locale.ROOT);
        if (NamedTextColor.NAMES.value(name) != null || name.matches("#[0-9a-f]{6}")) {
            return name;
        }
        r.problems().add(path + ": '" + value + "' is not a colour name or #rrggbb, using white");
        return "white";
    }

    static boolean validColor(String value) {
        String name = value.toLowerCase(Locale.ROOT);
        return NamedTextColor.NAMES.value(name) != null || name.matches("#[0-9a-f]{6}");
    }
}
