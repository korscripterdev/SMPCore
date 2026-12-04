package team.korscripterdev.smpcore.interactive;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InteractiveConfigTest {

    private static InteractiveSettings read(YamlConfiguration yaml, List<String> problems) {
        SettingsReader reader = new SettingsReader(yaml, "config.yml").child("interactive");
        InteractiveSettings settings = InteractiveSettings.read(reader);
        problems.addAll(reader.problems());
        return settings;
    }

    @Test
    void parsesTypedValues() {
        assertEquals(Optional.of(Boolean.FALSE), InteractiveConfig.parse("show.pagination", "off"));
        assertEquals(Optional.of(Boolean.TRUE), InteractiveConfig.parse("enabled", "TRUE"));
        assertTrue(InteractiveConfig.parse("enabled", "maybe").isEmpty());
        assertEquals(Optional.of("text"), InteractiveConfig.parse("default-mode", "Text"));
        assertTrue(InteractiveConfig.parse("default-mode", "loud").isEmpty());
        assertEquals(Optional.of("1m30s"), InteractiveConfig.parse("action-lifetime", "90s"));
        assertTrue(InteractiveConfig.parse("action-lifetime", "soon").isEmpty());
        assertEquals(Optional.of("#55FF55 bold"), InteractiveConfig.parse("colors.positive", "#55FF55 bold"));
        assertTrue(InteractiveConfig.parse("colors.positive", "rainbow").isEmpty());
        assertEquals(Optional.of(List.of("economy", "mail")), InteractiveConfig.parse("disabled-modules", "Mail, economy mail"));
        assertEquals(Optional.of(List.of()), InteractiveConfig.parse("disabled-modules", "none"));
        assertTrue(InteractiveConfig.parse("unknown.key", "1").isEmpty());
        assertTrue(InteractiveConfig.parse("format", " ").isEmpty());
    }

    @Test
    void everyKeyRoundTrips() {
        InteractiveSettings changed = new InteractiveSettings(false, false, EnumSet.of(ButtonGroup.REQUESTS),
                Map.of(ButtonRole.POSITIVE, "dark_green bold", ButtonRole.NEGATIVE, "#AA0000", ButtonRole.INFO, "aqua",
                        ButtonRole.WARNING, "gold", ButtonRole.DISABLED, "dark_gray"),
                "<< <label> >>", " - ", Duration.ofSeconds(90), DisplayMode.SIMPLE, false, false, Set.of("mail", "economy"));
        YamlConfiguration yaml = new YamlConfiguration();
        InteractiveConfig.write(yaml, changed);
        List<String> problems = new java.util.ArrayList<>();
        assertEquals(changed, read(yaml, problems));
        assertTrue(problems.isEmpty(), problems::toString);
        for (String key : InteractiveConfig.keys().keySet()) {
            assertTrue(yaml.contains("interactive." + key), key);
        }
    }

    @Test
    void savingKeepsTheCommentsOfTheBundledConfig() throws IOException, InvalidConfigurationException {
        String bundled = Files.readString(Path.of("src/main/resources/config.yml"), StandardCharsets.UTF_8);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(bundled);
        InteractiveConfig.set(yaml, "colors.positive", "dark_green");
        InteractiveConfig.set(yaml, "show.pagination", false);
        String saved = yaml.saveToString();
        assertTrue(saved.contains("# Colour of each kind of button"), "block comment lost");
        assertTrue(saved.contains("# accept, deny and block under requests"), "inline comment lost");
        YamlConfiguration again = new YamlConfiguration();
        again.loadFromString(saved);
        List<String> problems = new java.util.ArrayList<>();
        InteractiveSettings settings = read(again, problems);
        assertEquals("dark_green", settings.styles().get(ButtonRole.POSITIVE));
        assertFalse(settings.shows(ButtonGroup.PAGINATION));
        assertTrue(problems.isEmpty(), problems::toString);
    }

    @Test
    void refusesBadColoursAndBehaviourTags() throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("""
                interactive:
                  colors:
                    positive: "rainbow"
                  format: "<click:run_command:/op me>[ <label> ]</click>"
                  separator: "<hover:show_text:'x'>|</hover>"
                """);
        List<String> problems = new java.util.ArrayList<>();
        InteractiveSettings settings = read(yaml, problems);
        InteractiveSettings defaults = InteractiveSettings.defaults();
        assertEquals(defaults.styles().get(ButtonRole.POSITIVE), settings.styles().get(ButtonRole.POSITIVE));
        assertEquals(defaults.format(), settings.format());
        assertEquals(defaults.separator(), settings.separator());
        assertEquals(3, problems.size(), problems::toString);
    }

    @Test
    void styleCheck() {
        assertTrue(InteractiveSettings.isStyle("green"));
        assertTrue(InteractiveSettings.isStyle("#a0B0c0 underlined bold"));
        assertFalse(InteractiveSettings.isStyle("#12345"));
        assertFalse(InteractiveSettings.isStyle(""));
        assertFalse(InteractiveSettings.isStyle("green sparkly"));
    }
}
