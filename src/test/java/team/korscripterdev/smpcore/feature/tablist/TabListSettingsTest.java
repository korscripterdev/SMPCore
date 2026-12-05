package team.korscripterdev.smpcore.feature.tablist;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TabListSettingsTest {

    private static TabListSettings read(String yaml, List<String> problems) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        SettingsReader reader = new SettingsReader(config, "test");
        TabListSettings settings = TabListSettings.read(reader);
        problems.addAll(reader.problems());
        return settings;
    }

    @Test
    void stepsAsideOnlyWhereThePolicySays() {
        assertTrue(TabListSettings.manages(IntegrationPolicy.AUTO, false));
        assertFalse(TabListSettings.manages(IntegrationPolicy.AUTO, true));
        assertFalse(TabListSettings.manages(IntegrationPolicy.PREFER_EXTERNAL, true));
        assertTrue(TabListSettings.manages(IntegrationPolicy.PREFER_EXTERNAL, false));
        assertTrue(TabListSettings.manages(IntegrationPolicy.INTERNAL, true));
        assertTrue(TabListSettings.manages(IntegrationPolicy.PREFER_INTERNAL, true));
        assertFalse(TabListSettings.manages(IntegrationPolicy.EXTERNAL, false));
        assertFalse(TabListSettings.manages(IntegrationPolicy.DISABLED, false));
    }

    @Test
    void worldGroupsShareOneList() throws InvalidConfigurationException {
        List<String> problems = new ArrayList<>();
        TabListSettings s = read("per-world:\n  enabled: true\n  groups:\n    - \"survival, survival_nether\"\n    - \"lobby\"\n", problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertTrue(s.sameList("survival", "survival_nether"));
        assertTrue(s.sameList("creative", "creative"));
        assertFalse(s.sameList("survival", "lobby"));
        assertFalse(s.sameList("creative", "survival"));

        TabListSettings off = read("per-world:\n  enabled: false\n", problems);
        assertTrue(off.sameList("survival", "lobby"), "everyone shares one list when per-world is off");
    }

    @Test
    void weightIsTheHigherOfPermissionAndGroup() throws InvalidConfigurationException {
        List<String> problems = new ArrayList<>();
        TabListSettings s = read("sort:\n  permission-weights: true\n  groups:\n    Admin: 100\n    vip: 10\n", problems);
        assertEquals(100, s.weight(-1, "admin"), "group names ignore case");
        assertEquals(100, s.weight(5, "ADMIN"));
        assertEquals(500, s.weight(500, "vip"));
        assertEquals(0, s.weight(-1, "default"));
        assertEquals(0, s.weight(-1, null));
        assertEquals(TabListSettings.MAX_WEIGHT, s.weight(Integer.MAX_VALUE - 1, ""));

        TabListSettings groupsOnly = read("sort:\n  permission-weights: false\n  groups:\n    vip: 10\n", problems);
        assertEquals(10, groupsOnly.weight(500, "vip"), "permission weights can be switched off");
    }

    @Test
    void unknownPolicyIsReportedAndBundledConfigReadsCleanly() throws InvalidConfigurationException, IOException {
        List<String> problems = new ArrayList<>();
        TabListSettings s = read("policy: sometimes\nrefresh-interval: 1ms\n", problems);
        assertEquals(IntegrationPolicy.AUTO, s.policy());
        assertEquals(2, problems.size(), problems.toString());
        assertEquals(Duration.ofSeconds(2), s.interval(), "out of range falls back to the default");

        YamlConfiguration bundled = new YamlConfiguration();
        try (InputStreamReader in = new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream("/modules/tablist/config.yml")), StandardCharsets.UTF_8)) {
            bundled.load(in);
        }
        SettingsReader reader = new SettingsReader(bundled, "bundled");
        TabListSettings defaults = TabListSettings.read(reader);
        assertTrue(reader.problems().isEmpty(), reader.problems().toString());
        assertEquals(List.of("TAB"), defaults.externalPlugins());
        assertEquals(100, defaults.weight(-1, "admin"));
        assertTrue(defaults.header().isEmpty());
        assertFalse(defaults.perWorld());
    }
}
