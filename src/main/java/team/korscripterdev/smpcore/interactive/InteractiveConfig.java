package team.korscripterdev.smpcore.interactive;

import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.configuration.Durations;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * The keys of the interactive section that can be changed in game, how a typed value is read for each, and how
 * settings are written back to config.yml. Writing only sets values, so the comments in the file stay.
 */
public final class InteractiveConfig {

    public static final String SECTION = "interactive";

    public enum Kind { BOOLEAN, TEXT, STYLE, MODE, DURATION, MODULES }

    private static final Map<String, Kind> KEYS = new LinkedHashMap<>();

    static {
        KEYS.put("enabled", Kind.BOOLEAN);
        KEYS.put("hover", Kind.BOOLEAN);
        for (ButtonGroup group : ButtonGroup.values()) {
            KEYS.put("show." + group.configKey(), Kind.BOOLEAN);
        }
        for (ButtonRole role : ButtonRole.values()) {
            KEYS.put("colors." + role.configKey(), Kind.STYLE);
        }
        KEYS.put("format", Kind.TEXT);
        KEYS.put("separator", Kind.TEXT);
        KEYS.put("action-lifetime", Kind.DURATION);
        KEYS.put("default-mode", Kind.MODE);
        KEYS.put("bedrock-fallback", Kind.BOOLEAN);
        KEYS.put("confirm-important-actions", Kind.BOOLEAN);
        KEYS.put("disabled-modules", Kind.MODULES);
    }

    private InteractiveConfig() {
    }

    /** Every changeable key, in the order of config.yml. */
    public static Map<String, Kind> keys() {
        return Collections.unmodifiableMap(KEYS);
    }

    public static Optional<Kind> kind(String key) {
        return Optional.ofNullable(KEYS.get(key));
    }

    /**
     * Reads a typed value for {@code key}. Returns empty when the key is unknown or the value cannot be right for
     * it; finer checks (ranges, {@code <label>} in the format) are left to {@link InteractiveSettings#read}.
     */
    public static Optional<Object> parse(String key, String raw) {
        Kind kind = KEYS.get(key);
        if (kind == null || raw == null) {
            return Optional.empty();
        }
        String value = raw.trim();
        return switch (kind) {
            case BOOLEAN -> switch (value.toLowerCase(Locale.ROOT)) {
                case "true", "on", "yes" -> Optional.of(Boolean.TRUE);
                case "false", "off", "no" -> Optional.of(Boolean.FALSE);
                default -> Optional.empty();
            };
            case MODE -> DisplayMode.parse(value).map(DisplayMode::id);
            case DURATION -> Optional.ofNullable(Durations.parse(value)).map(Durations::format);
            case STYLE -> InteractiveSettings.isStyle(value) ? Optional.of(value) : Optional.empty();
            case TEXT -> value.isEmpty() && !key.equals("separator") ? Optional.empty() : Optional.of(raw);
            case MODULES -> Optional.of(modules(value));
        };
    }

    private static List<String> modules(String value) {
        TreeSet<String> ids = new TreeSet<>();
        for (String part : value.split("[,\\s]+")) {
            String id = part.trim().toLowerCase(Locale.ROOT);
            if (!id.isEmpty() && !id.equals("none") && !id.equals("-")) {
                ids.add(id);
            }
        }
        return new ArrayList<>(ids);
    }

    /** Sets one already parsed value. */
    public static void set(ConfigurationSection root, String key, Object value) {
        root.set(SECTION + "." + key, value);
    }

    /** Writes every changeable value of {@code settings}. */
    public static void write(ConfigurationSection root, InteractiveSettings settings) {
        for (String key : KEYS.keySet()) {
            set(root, key, value(settings, key));
        }
    }

    /** The value of {@code key} in the form it is stored in config.yml. */
    public static Object value(InteractiveSettings settings, String key) {
        if (key.startsWith("show.")) {
            String group = key.substring("show.".length());
            for (ButtonGroup g : ButtonGroup.values()) {
                if (g.configKey().equals(group)) {
                    return settings.shows(g);
                }
            }
        }
        if (key.startsWith("colors.")) {
            String role = key.substring("colors.".length());
            for (ButtonRole r : ButtonRole.values()) {
                if (r.configKey().equals(role)) {
                    return settings.styles().get(r);
                }
            }
        }
        return switch (key) {
            case "enabled" -> settings.enabled();
            case "hover" -> settings.hover();
            case "format" -> settings.format();
            case "separator" -> settings.separator();
            case "action-lifetime" -> Durations.format(settings.actionLifetime());
            case "default-mode" -> settings.defaultMode().id();
            case "bedrock-fallback" -> settings.bedrockFallback();
            case "confirm-important-actions" -> settings.confirmations();
            case "disabled-modules" -> new ArrayList<>(new TreeSet<>(settings.disabledModules()));
            default -> throw new IllegalArgumentException("unknown interactive key " + key);
        };
    }

    /** The value as one line of text, for listings. */
    public static String text(InteractiveSettings settings, String key) {
        Object value = value(settings, key);
        if (value instanceof List<?> list) {
            return list.isEmpty() ? "-" : String.join(", ", list.stream().map(String::valueOf).toList());
        }
        return String.valueOf(value);
    }

    /** Seconds for the lifetime slider, kept inside its 10 s to 1 h range. */
    public static int lifetimeSeconds(Duration lifetime) {
        return (int) Math.max(10, Math.min(3600, lifetime.toSeconds()));
    }
}
