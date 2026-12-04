package team.korscripterdev.smpcore.localization;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Loads every {@code languages/<locale>/<file>.yml} below a directory into flat key maps.
 * Keeps no Bukkit server state so it can be used by tests and the reload validator.
 */
public final class LanguageStore {

    private final Map<String, Map<String, String>> byLocale;

    private LanguageStore(Map<String, Map<String, String>> byLocale) {
        this.byLocale = byLocale;
    }

    public static LanguageStore load(Path languagesDirectory, List<String> problems) throws IOException {
        Map<String, Map<String, String>> result = new HashMap<>();
        if (!Files.isDirectory(languagesDirectory)) {
            return new LanguageStore(result);
        }
        try (Stream<Path> locales = Files.list(languagesDirectory)) {
            for (Path localeDir : locales.filter(Files::isDirectory).sorted().toList()) {
                String locale = Locales.normalize(localeDir.getFileName().toString());
                Map<String, String> messages = new HashMap<>();
                try (Stream<Path> files = Files.list(localeDir)) {
                    for (Path file : files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                        readInto(file, messages, problems);
                    }
                }
                result.put(locale, messages);
            }
        }
        return new LanguageStore(result);
    }

    static void readInto(Path file, Map<String, String> target, List<String> problems) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            problems.add(file + ": " + e.getMessage());
            return;
        }
        for (String key : yaml.getKeys(true)) {
            if (yaml.isConfigurationSection(key)) {
                continue;
            }
            Object value = yaml.get(key);
            String text;
            if (value instanceof List<?> list) {
                List<String> lines = new ArrayList<>(list.size());
                for (Object line : list) {
                    lines.add(String.valueOf(line));
                }
                text = String.join("\n", lines);
            } else {
                text = String.valueOf(value);
            }
            String previous = target.put(key, text);
            if (previous != null) {
                problems.add(file + ": key '" + key + "' is defined in more than one file");
            }
        }
    }

    public Map<String, String> messages(String locale) {
        return byLocale.getOrDefault(locale, Map.of());
    }

    public List<String> locales() {
        return byLocale.keySet().stream().sorted().toList();
    }

    public String find(String locale, String key) {
        Map<String, String> messages = byLocale.get(locale);
        return messages == null ? null : messages.get(key);
    }
}
