package team.korscripterdev.smpcore.feature.welcome;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WelcomeTest {

    @Test
    void shippedConfigReadsWithoutProblems() {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resources.resolve("modules/welcome/config.yml").toFile());
        SettingsReader reader = new SettingsReader(yaml, "modules/welcome/config.yml");
        WelcomeModule.Settings settings = WelcomeModule.Settings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals(new WelcomeModule.KitItem("BREAD", 16), settings.kit().getFirst());
        assertEquals(4, settings.kit().size());
        assertEquals(3, settings.welcomeBackAfter().toDays());
    }

    @Test
    void badKitEntriesAreReported() {
        SettingsReader reader = new SettingsReader(new YamlConfiguration(), "test");
        assertNull(WelcomeModule.KitItem.parse("NOT_AN_ITEM 3", reader));
        assertEquals(new WelcomeModule.KitItem("TORCH", 1), WelcomeModule.KitItem.parse("torch many", reader));
        assertEquals(new WelcomeModule.KitItem("TORCH", 6400), WelcomeModule.KitItem.parse("torch 99999", reader));
        assertEquals(2, reader.problems().size());
    }
}
