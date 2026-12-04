package team.korscripterdev.smpcore.configuration;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * A YAML file on disk paired with optional bundled defaults.
 * Missing keys are filled in from the defaults; values the server owner changed are never replaced.
 */
public final class YamlFile {

    private final Path path;
    private YamlConfiguration yaml = new YamlConfiguration();

    public YamlFile(Path path) {
        this.path = Objects.requireNonNull(path, "path");
    }

    public Path path() {
        return path;
    }

    public YamlConfiguration yaml() {
        return yaml;
    }

    public boolean exists() {
        return Files.isRegularFile(path);
    }

    /**
     * Parses the file without replacing the live configuration. Used for validate-before-apply reloads.
     */
    public YamlConfiguration parse() throws IOException, InvalidConfigurationException {
        YamlConfiguration fresh = new YamlConfiguration();
        if (exists()) {
            fresh.loadFromString(Files.readString(path, StandardCharsets.UTF_8));
        }
        return fresh;
    }

    public void load() throws IOException, InvalidConfigurationException {
        this.yaml = parse();
    }

    public void replace(YamlConfiguration parsed) {
        this.yaml = parsed;
    }

    public void save() throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temp, yaml.saveToString(), StandardCharsets.UTF_8);
        Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Writes the defaults verbatim when the file does not exist yet (keeping their comments),
     * otherwise adds only the keys that are missing.
     *
     * @return the number of keys that were added
     */
    public int installDefaults(InputStream defaults) throws IOException, InvalidConfigurationException {
        if (defaults == null) {
            if (exists()) {
                load();
            }
            return 0;
        }
        byte[] bytes = defaults.readAllBytes();
        if (!exists()) {
            Files.createDirectories(path.getParent());
            Files.write(path, bytes);
            load();
            return 0;
        }
        load();
        YamlConfiguration bundled = new YamlConfiguration();
        try (Reader reader = new InputStreamReader(new java.io.ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            bundled.load(reader);
        }
        int added = merge(bundled, yaml);
        if (added > 0) {
            save();
        }
        return added;
    }

    static int merge(ConfigurationSection source, ConfigurationSection target) {
        int added = 0;
        for (String key : source.getKeys(true)) {
            if (source.isConfigurationSection(key)) {
                continue;
            }
            if (!target.contains(key, true)) {
                target.set(key, source.get(key));
                target.setComments(key, source.getComments(key));
                added++;
            }
        }
        return added;
    }
}
