package team.korscripterdev.smpcore.feature.combat;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatTest {

    private static final java.util.function.Predicate<String> NONE = node -> false;

    @Test
    void blacklistBlocksEveryLabelOfACommand() {
        CommandPolicy policy = new CommandPolicy(CommandPolicy.Mode.BLACKLIST, List.of("home"), Map.of(), true);
        assertFalse(policy.allowed(List.of("home"), NONE));
        assertFalse(policy.allowed(List.of("h", "home", "h"), NONE), "short form of a listed command");
        assertFalse(policy.allowed(List.of("smpcore:home"), NONE), "namespaced label");
        assertFalse(policy.allowed(List.of("/HOME"), NONE));
        assertTrue(policy.allowed(List.of("msg"), NONE));
    }

    @Test
    void whitelistAllowsOnlyListed() {
        CommandPolicy policy = new CommandPolicy(CommandPolicy.Mode.WHITELIST, List.of("msg", "r"), Map.of(), true);
        assertTrue(policy.allowed(List.of("msg"), NONE));
        assertTrue(policy.allowed(List.of("tell", "message", "msg"), NONE));
        assertFalse(policy.allowed(List.of("spawn"), NONE));
    }

    @Test
    void blockAllAllowAllAndPermission() {
        assertFalse(new CommandPolicy(CommandPolicy.Mode.BLOCK_ALL, List.of(), Map.of(), true).allowed(List.of("msg"), NONE));
        assertTrue(new CommandPolicy(CommandPolicy.Mode.ALLOW_ALL, List.of(), Map.of(), true).allowed(List.of("spawn"), NONE));
        CommandPolicy byPermission = new CommandPolicy(CommandPolicy.Mode.PERMISSION, List.of(), Map.of(), true);
        assertTrue(byPermission.allowed(List.of("spawn"), Set.of("smpcore.combat.command.spawn")::contains));
        assertFalse(byPermission.allowed(List.of("home"), Set.of("smpcore.combat.command.spawn")::contains));
    }

    @Test
    void customRulesUseFirstMatchingLabelThenDefault() {
        CommandPolicy policy = new CommandPolicy(CommandPolicy.Mode.CUSTOM, List.of(), Map.of("spawn", false, "Msg", true), true);
        assertFalse(policy.allowed(List.of("spawn"), NONE));
        assertTrue(policy.allowed(List.of("msg"), NONE));
        assertTrue(policy.allowed(List.of("anything"), NONE));
        CommandPolicy denyByDefault = new CommandPolicy(CommandPolicy.Mode.CUSTOM, List.of(), Map.of("msg", true), false);
        assertFalse(denyByDefault.allowed(List.of("anything"), NONE));
        assertTrue(denyByDefault.allowed(List.of("msg"), NONE));
    }

    @Test
    void zonesIncludeBothCorners() {
        CombatZone zone = CombatZone.of("Spawn", "world", 10, 60, 10, -10, 80, -10);
        assertTrue(zone.contains("world", -10, 60, -10));
        assertTrue(zone.contains("world", 10.9, 80.5, 10.9));
        assertFalse(zone.contains("world", 11, 70, 0));
        assertFalse(zone.contains("nether", 0, 70, 0));
        assertEquals(21L * 21 * 21, zone.volume());
        assertEquals("spawn", zone.key());
    }

    @Test
    void wallUsesOnlyTheSideFaces() {
        CombatZone zone = CombatZone.of("z", "world", 0, 0, 0, 10, 10, 10);
        assertTrue(zone.onSide(0, 5, 5));
        assertTrue(zone.onSide(5, 5, 10));
        assertFalse(zone.onSide(5, 5, 5), "inside");
        assertFalse(zone.onSide(-1, 5, 5), "outside");
        assertFalse(zone.onSide(0, 11, 5), "above");
        assertEquals(0, zone.distance(5, 5));
        assertEquals(4, zone.distance(-4, 5), 1e-9);
        assertEquals(4, zone.distance(15, 5), 1e-9, "the block at x=10 reaches to x=11");
    }

    @Test
    void wallFadesRedOrangeYellowThenClear() {
        assertEquals(0, EscapeWall.shade(0, 6, 3));
        assertEquals(0, EscapeWall.shade(1.9, 6, 3));
        assertEquals(1, EscapeWall.shade(2.5, 6, 3));
        assertEquals(2, EscapeWall.shade(5.9, 6, 3));
        assertEquals(2, EscapeWall.shade(6, 6, 3));
        assertEquals(-1, EscapeWall.shade(6.1, 6, 3));
    }

    @Test
    void shippedConfigReadsWithoutProblems() {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resources.resolve("modules/combat/config.yml").toFile());
        SettingsReader reader = new SettingsReader(yaml, "modules/combat/config.yml");
        CombatSettings settings = CombatSettings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals(15, settings.duration().toSeconds());
        assertEquals(CommandPolicy.Mode.BLACKLIST, settings.commands().mode());
        assertFalse(settings.commands().allowed(List.of("home"), NONE));
        assertTrue(settings.killOnLogout());
        assertTrue(settings.wallEnabled());
        assertEquals(3, settings.wallMaterials().size());
    }
}
