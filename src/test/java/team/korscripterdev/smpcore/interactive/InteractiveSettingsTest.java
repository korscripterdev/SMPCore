package team.korscripterdev.smpcore.interactive;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InteractiveSettingsTest {

    private static InteractiveSettings read(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return InteractiveSettings.read(new SettingsReader(yaml, "config.yml").child("interactive"));
    }

    @Test
    void missingSectionUsesDefaults() throws InvalidConfigurationException {
        InteractiveSettings settings = read("other: 1");
        assertEquals(InteractiveSettings.defaults(), settings);
    }

    @Test
    void readsEverySwitch() throws InvalidConfigurationException {
        InteractiveSettings settings = read("""
                interactive:
                  enabled: false
                  hover: false
                  show:
                    pagination: false
                  colors:
                    positive: "#00FF00 bold"
                  format: "<<label>>"
                  separator: " / "
                  action-lifetime: 30s
                  default-mode: text
                  bedrock-fallback: false
                  confirm-important-actions: false
                  disabled-modules: [Economy]
                """);
        assertFalse(settings.enabled());
        assertFalse(settings.hover());
        assertFalse(settings.shows(ButtonGroup.PAGINATION));
        assertTrue(settings.shows(ButtonGroup.REQUESTS));
        assertEquals("#00FF00 bold", settings.styles().get(ButtonRole.POSITIVE));
        assertEquals("red", settings.styles().get(ButtonRole.NEGATIVE));
        assertEquals("<<label>>", settings.format());
        assertEquals(" / ", settings.separator());
        assertEquals(Duration.ofSeconds(30), settings.actionLifetime());
        assertEquals(DisplayMode.TEXT, settings.defaultMode());
        assertFalse(settings.bedrockFallback());
        assertFalse(settings.confirmations());
        assertTrue(settings.disabledModules().contains("economy"));
    }

    @Test
    void rejectsAFormatWithoutLabelAndAnUnknownMode() throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("interactive:\n  format: \"[ ]\"\n  default-mode: fancy\n");
        SettingsReader reader = new SettingsReader(yaml, "config.yml");
        InteractiveSettings settings = InteractiveSettings.read(reader.child("interactive"));
        assertEquals("[ <label> ]", settings.format());
        assertEquals(DisplayMode.FULL, settings.defaultMode());
        assertEquals(2, reader.problems().size());
    }

    @Test
    void floodgateUuidsCountAsBedrock() {
        assertTrue(Interactions.isBedrock(new java.util.UUID(0, 2535412345678901L)));
        assertFalse(Interactions.isBedrock(java.util.UUID.randomUUID()));
    }
}
