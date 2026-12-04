package team.korscripterdev.smpcore.command;

import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Server owner overrides for one command, stored in commands/<module>.yml.
 */
public record CommandSettings(
        boolean enabled,
        String name,
        String shortName,
        List<String> aliases,
        String permission,
        boolean console,
        Duration cooldown,
        Set<String> disabledWorlds,
        boolean log) {

    public static CommandSettings defaults(CommandSpec spec) {
        return new CommandSettings(true, spec.name(), spec.shortName(), spec.aliases(), spec.permission(),
                !spec.playerOnly(), Duration.ZERO, Set.of(), true);
    }

    public static CommandSettings read(SettingsReader reader, CommandSpec spec) {
        CommandSettings def = defaults(spec);
        return new CommandSettings(
                reader.bool("enabled", def.enabled()),
                label(reader.string("name", def.name()), def.name(), reader),
                label(reader.string("short", def.shortName()), def.shortName(), reader),
                reader.strings("aliases", def.aliases()).stream().map(a -> a.toLowerCase(Locale.ROOT).trim())
                        .filter(a -> !a.isEmpty()).toList(),
                reader.string("permission", def.permission()),
                !spec.playerOnly() && reader.bool("console", true),
                reader.duration("cooldown", Duration.ZERO, Duration.ZERO, Duration.ofDays(365)),
                reader.strings("disabled-worlds", List.of()).stream().collect(Collectors.toUnmodifiableSet()),
                reader.bool("log", def.log()));
    }

    private static String label(String value, String fallback, SettingsReader reader) {
        String label = value.toLowerCase(Locale.ROOT).trim();
        if (label.isEmpty() || label.contains(" ") || label.contains(":")) {
            reader.problems().add("Invalid command label '" + value + "', using " + fallback);
            return fallback;
        }
        return label;
    }

    public List<String> labels() {
        List<String> labels = new ArrayList<>();
        labels.add(name);
        if (!shortName.isEmpty() && !shortName.equals(name)) {
            labels.add(shortName);
        }
        for (String alias : aliases) {
            if (!labels.contains(alias)) {
                labels.add(alias);
            }
        }
        return labels;
    }

    public void writeTo(ConfigurationSection section) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("enabled", enabled);
        values.put("name", name);
        values.put("short", shortName);
        values.put("aliases", aliases);
        values.put("permission", permission);
        values.put("console", console);
        values.put("cooldown", cooldown.isZero() ? "0s" : team.korscripterdev.smpcore.configuration.Durations.format(cooldown));
        values.put("disabled-worlds", List.copyOf(disabledWorlds));
        values.put("log", log);
        values.forEach((key, value) -> {
            if (!section.contains(key)) {
                section.set(key, value);
            }
        });
    }
}
