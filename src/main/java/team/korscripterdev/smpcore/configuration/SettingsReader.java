package team.korscripterdev.smpcore.configuration;

import org.bukkit.configuration.ConfigurationSection;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Typed, range checked access to a configuration section. Invalid values fall back to the default
 * and are recorded so reload validation can report them instead of failing silently.
 */
public final class SettingsReader {

    private final ConfigurationSection section;
    private final String source;
    private final List<String> problems;

    public SettingsReader(ConfigurationSection section, String source) {
        this(section, source, new ArrayList<>());
    }

    private SettingsReader(ConfigurationSection section, String source, List<String> problems) {
        this.section = section;
        this.source = source;
        this.problems = problems;
    }

    public SettingsReader child(String path) {
        ConfigurationSection child = section == null ? null : section.getConfigurationSection(path);
        return new SettingsReader(child, source + ":" + path, problems);
    }

    /** The file and section these values come from, for problem messages. */
    public String source() {
        return source;
    }

    public List<String> problems() {
        return problems;
    }

    public boolean has(String path) {
        return section != null && section.contains(path);
    }

    public ConfigurationSection section() {
        return section;
    }

    public boolean bool(String path, boolean def) {
        if (!has(path)) {
            return def;
        }
        Object value = section.get(path);
        if (value instanceof Boolean b) {
            return b;
        }
        problems.add(source + ":" + path + " must be true or false, using " + def);
        return def;
    }

    public int integer(String path, int def, int min, int max) {
        if (!has(path)) {
            return def;
        }
        Object value = section.get(path);
        if (!(value instanceof Number n)) {
            problems.add(source + ":" + path + " must be a whole number, using " + def);
            return def;
        }
        long v = n.longValue();
        if (v < min || v > max) {
            problems.add(source + ":" + path + " must be between " + min + " and " + max + ", using " + def);
            return def;
        }
        return (int) v;
    }

    public long longValue(String path, long def, long min, long max) {
        if (!has(path)) {
            return def;
        }
        Object value = section.get(path);
        if (!(value instanceof Number n)) {
            problems.add(source + ":" + path + " must be a whole number, using " + def);
            return def;
        }
        long v = n.longValue();
        if (v < min || v > max) {
            problems.add(source + ":" + path + " must be between " + min + " and " + max + ", using " + def);
            return def;
        }
        return v;
    }

    public double decimal(String path, double def, double min, double max) {
        if (!has(path)) {
            return def;
        }
        Object value = section.get(path);
        if (!(value instanceof Number n)) {
            problems.add(source + ":" + path + " must be a number, using " + def);
            return def;
        }
        double v = n.doubleValue();
        if (Double.isNaN(v) || v < min || v > max) {
            problems.add(source + ":" + path + " must be between " + min + " and " + max + ", using " + def);
            return def;
        }
        return v;
    }

    public String string(String path, String def) {
        if (!has(path)) {
            return def;
        }
        Object value = section.get(path);
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        problems.add(source + ":" + path + " must be text, using '" + def + "'");
        return def;
    }

    public List<String> strings(String path, List<String> def) {
        if (!has(path)) {
            return def;
        }
        if (!section.isList(path)) {
            problems.add(source + ":" + path + " must be a list, using " + def);
            return def;
        }
        return List.copyOf(section.getStringList(path));
    }

    public <E extends Enum<E>> E enumValue(String path, Class<E> type, E def) {
        if (!has(path)) {
            return def;
        }
        String raw = String.valueOf(section.get(path)).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return Enum.valueOf(type, raw);
        } catch (IllegalArgumentException e) {
            problems.add(source + ":" + path + " has unknown value '" + raw + "', using " + def);
            return def;
        }
    }

    /**
     * Reads durations written as plain seconds or with a unit suffix: 500ms, 30s, 5m, 2h, 7d.
     */
    public Duration duration(String path, Duration def, Duration min, Duration max) {
        if (!has(path)) {
            return def;
        }
        Duration parsed = Durations.parse(String.valueOf(section.get(path)));
        if (parsed == null) {
            problems.add(source + ":" + path + " is not a valid duration, using " + Durations.format(def));
            return def;
        }
        if (parsed.compareTo(min) < 0 || parsed.compareTo(max) > 0) {
            problems.add(source + ":" + path + " must be between " + Durations.format(min) + " and "
                    + Durations.format(max) + ", using " + Durations.format(def));
            return def;
        }
        return parsed;
    }
}
