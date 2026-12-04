package team.korscripterdev.smpcore.interactive;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The interactive section of config.yml.
 *
 * @param enabled         when false nobody gets clickable buttons; typed command hints are shown instead
 * @param hover           hover text on buttons
 * @param groups          button groups that are shown
 * @param styles          colour and decoration of each role, in the {@code "#55FF55 bold"} form
 * @param format          MiniMessage around a button's label; {@code <label>} is the label
 * @param separator       MiniMessage placed between buttons
 * @param actionLifetime  how long one-time buttons such as accept or confirm keep working
 * @param defaultMode     mode for players who have not picked one
 * @param bedrockFallback show typed command hints to Bedrock players joined through Floodgate
 * @param confirmations   ask before important actions such as deleting data or changing balances
 * @param disabledModules modules whose messages get no buttons
 */
public record InteractiveSettings(
        boolean enabled,
        boolean hover,
        Set<ButtonGroup> groups,
        Map<ButtonRole, String> styles,
        String format,
        String separator,
        Duration actionLifetime,
        DisplayMode defaultMode,
        boolean bedrockFallback,
        boolean confirmations,
        Set<String> disabledModules) {

    /** Tags that would change what a button does or hide its real hover text. */
    private static final Pattern BEHAVIOUR_TAGS = Pattern.compile("<\\s*/?\\s*(click|hover|insert|insertion)\\b", Pattern.CASE_INSENSITIVE);

    public static InteractiveSettings defaults() {
        Map<ButtonRole, String> styles = new EnumMap<>(ButtonRole.class);
        for (ButtonRole role : ButtonRole.values()) {
            styles.put(role, role.defaultStyle());
        }
        return new InteractiveSettings(true, true, EnumSet.allOf(ButtonGroup.class), Map.copyOf(styles),
                "[ <label> ]", " <white>|</white> ", Duration.ofMinutes(5), DisplayMode.FULL, true, true, Set.of());
    }

    public static InteractiveSettings read(SettingsReader reader) {
        InteractiveSettings def = defaults();
        Set<ButtonGroup> groups = EnumSet.noneOf(ButtonGroup.class);
        for (ButtonGroup group : ButtonGroup.values()) {
            if (reader.bool("show." + group.configKey(), true)) {
                groups.add(group);
            }
        }
        Map<ButtonRole, String> styles = new EnumMap<>(ButtonRole.class);
        for (ButtonRole role : ButtonRole.values()) {
            String style = reader.string("colors." + role.configKey(), role.defaultStyle());
            if (!isStyle(style)) {
                reader.problems().add(reader.source() + ".colors." + role.configKey() + " '" + style
                        + "' is not a colour name, #RRGGBB or decoration, using " + role.defaultStyle());
                style = role.defaultStyle();
            }
            styles.put(role, style);
        }
        String format = reader.string("format", def.format());
        if (!format.contains("<label>")) {
            reader.problems().add(reader.source() + ".format has no <label>, using " + def.format());
            format = def.format();
        } else if (BEHAVIOUR_TAGS.matcher(format).find()) {
            reader.problems().add(reader.source() + ".format must not contain click, hover or insert tags, using " + def.format());
            format = def.format();
        }
        String separator = reader.string("separator", def.separator());
        if (BEHAVIOUR_TAGS.matcher(separator).find()) {
            reader.problems().add(reader.source() + ".separator must not contain click, hover or insert tags, using the default");
            separator = def.separator();
        }
        String modeName = reader.string("default-mode", def.defaultMode().id());
        DisplayMode mode = DisplayMode.parse(modeName).orElse(null);
        if (mode == null) {
            reader.problems().add(reader.source() + ".default-mode '" + modeName + "' must be full, simple or text, using full");
            mode = DisplayMode.FULL;
        }
        Set<String> disabled = new java.util.HashSet<>();
        for (String module : reader.strings("disabled-modules", List.of())) {
            disabled.add(module.trim().toLowerCase(Locale.ROOT));
        }
        return new InteractiveSettings(
                reader.bool("enabled", true),
                reader.bool("hover", true),
                groups,
                Map.copyOf(styles),
                format,
                separator,
                reader.duration("action-lifetime", def.actionLifetime(), Duration.ofSeconds(10), Duration.ofHours(1)),
                mode,
                reader.bool("bedrock-fallback", true),
                reader.bool("confirm-important-actions", true),
                Set.copyOf(disabled));
    }

    /** True for one or more of: a colour name, {@code #RRGGBB}, or a decoration such as bold. */
    public static boolean isStyle(String definition) {
        if (definition == null || definition.isBlank()) {
            return false;
        }
        for (String token : definition.trim().split(" +")) {
            String lower = token.toLowerCase(Locale.ROOT);
            boolean known = lower.startsWith("#") ? lower.length() == 7 && TextColor.fromHexString(lower) != null
                    : NamedTextColor.NAMES.value(lower) != null || TextDecoration.NAMES.value(lower) != null;
            if (!known) {
                return false;
            }
        }
        return true;
    }

    public boolean shows(ButtonGroup group) {
        return groups.contains(group);
    }
}
