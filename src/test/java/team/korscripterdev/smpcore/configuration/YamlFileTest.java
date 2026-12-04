package team.korscripterdev.smpcore.configuration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class YamlFileTest {

    @Test
    void addsMissingKeysWithoutReplacingEditedValues(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("config.yml");
        Files.writeString(path, "a: 5\nnested:\n  keep: custom\n");
        YamlFile file = new YamlFile(path);
        int added = file.installDefaults(new ByteArrayInputStream(
                "a: 1\nb: 2\nnested:\n  keep: default\n  added: true\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, added);
        file.load();
        assertEquals(5, file.yaml().getInt("a"));
        assertEquals(2, file.yaml().getInt("b"));
        assertEquals("custom", file.yaml().getString("nested.keep"));
        assertEquals(true, file.yaml().getBoolean("nested.added"));
    }

    @Test
    void copiesDefaultsVerbatimWhenMissing(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("new.yml");
        String content = "# comment kept\nvalue: 3\n";
        new YamlFile(path).installDefaults(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        assertEquals(content, Files.readString(path));
    }

    @Test
    void settingsReaderFallsBackOnInvalidValues(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("s.yml");
        Files.writeString(path, "count: 500\nflag: maybe\ntime: 5m\n");
        YamlFile file = new YamlFile(path);
        file.load();
        SettingsReader reader = new SettingsReader(file.yaml(), "s.yml");
        assertEquals(10, reader.integer("count", 10, 0, 100));
        assertEquals(true, reader.bool("flag", true));
        assertEquals(java.time.Duration.ofMinutes(5), reader.duration("time", java.time.Duration.ZERO,
                java.time.Duration.ZERO, java.time.Duration.ofHours(1)));
        assertEquals(2, reader.problems().size());
    }
}
