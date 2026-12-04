package team.korscripterdev.smpcore.lifecycle;

import org.bukkit.configuration.file.YamlConfiguration;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.core.PerformanceMode;
import team.korscripterdev.smpcore.interactive.InteractiveSettings;
import team.korscripterdev.smpcore.localization.Locales;

import java.time.Duration;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The values of config.yml, read and validated in one place so a reload can check them before applying.
 */
public record CoreSettings(
        String defaultLocale,
        boolean detectClientLocale,
        String forcedLocale,
        Map<String, String> styles,
        boolean escMenu,
        boolean quickActions,
        Duration dialogCallbackLifetime,
        Duration logRetention,
        Set<LogCategory> logCategories,
        ZoneId zone,
        PerformanceMode performanceMode,
        InteractiveSettings interactive,
        List<String> problems) {

    public static final int CONFIG_VERSION = 1;

    public static CoreSettings read(YamlConfiguration yaml, List<String> availableLocales) {
        SettingsReader reader = new SettingsReader(yaml, "config.yml");
        String locale = Locales.normalize(reader.string("language.default", Locales.FALLBACK));
        if (!availableLocales.contains(locale)) {
            reader.problems().add("config.yml:language.default '" + locale + "' has no language files, using " + Locales.FALLBACK);
            locale = Locales.FALLBACK;
        }
        String forced = Locales.normalize(reader.string("language.forced", ""));
        if (!forced.isEmpty() && !availableLocales.contains(forced)) {
            reader.problems().add("config.yml:language.forced '" + forced + "' has no language files, ignoring it");
            forced = "";
        }
        Map<String, String> styles = new LinkedHashMap<>();
        styles.put("success", "green");
        styles.put("error", "red");
        styles.put("warn", "gold");
        styles.put("info", "gray");
        styles.put("accent", "aqua");
        styles.put("muted", "dark_gray");
        styles.put("highlight", "yellow");
        SettingsReader styleReader = reader.child("styles");
        for (String key : List.copyOf(styles.keySet())) {
            styles.put(key, styleReader.string(key, styles.get(key)));
        }
        Set<LogCategory> categories = EnumSet.noneOf(LogCategory.class);
        for (String name : reader.strings("logging.categories", List.of("all"))) {
            if (name.equalsIgnoreCase("all")) {
                categories.addAll(EnumSet.allOf(LogCategory.class));
                continue;
            }
            try {
                categories.add(LogCategory.valueOf(name.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                reader.problems().add("config.yml:logging.categories has unknown category '" + name + "'");
            }
        }
        ZoneId zone = ZoneId.systemDefault();
        String zoneName = reader.string("logging.timezone", "system");
        if (!zoneName.equalsIgnoreCase("system")) {
            try {
                zone = ZoneId.of(zoneName);
            } catch (Exception e) {
                reader.problems().add("config.yml:logging.timezone '" + zoneName + "' is not a time zone, using the system zone");
            }
        }
        String storage = reader.string("storage.type", "sqlite");
        if (!storage.equalsIgnoreCase("sqlite")) {
            reader.problems().add("config.yml:storage.type '" + storage + "' is not available in this build, using sqlite");
        }
        InteractiveSettings interactive = InteractiveSettings.read(reader.child("interactive"));
        return new CoreSettings(
                locale,
                reader.bool("language.detect-client", true),
                forced,
                Map.copyOf(styles),
                reader.bool("esc-menu.enabled", true),
                reader.bool("esc-menu.quick-actions", true),
                reader.duration("dialogs.callback-lifetime", Duration.ofMinutes(10), Duration.ofSeconds(30), Duration.ofHours(6)),
                reader.duration("logging.retention", Duration.ofDays(30), Duration.ZERO, Duration.ofDays(3650)),
                categories,
                zone,
                reader.enumValue("performance.mode", PerformanceMode.class, PerformanceMode.BALANCED),
                interactive,
                List.copyOf(reader.problems()));
    }
}
